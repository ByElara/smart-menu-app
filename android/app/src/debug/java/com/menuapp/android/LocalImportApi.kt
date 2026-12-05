package com.menuapp.android

import com.menuapp.android.imageimport.*
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import okio.BufferedSink
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

internal fun createImportApi(): ImportApi? = BuildConfig.LOCAL_MENU_TOKEN.takeIf { it.isNotBlank() }?.let(::LocalImportApi)

private class LocalImportApi(private val token: String) : ImportApi {
    private val http = OkHttpClient.Builder().callTimeout(15, TimeUnit.SECONDS).connectTimeout(4, TimeUnit.SECONDS)
        .followRedirects(false).retryOnConnectionFailure(false).build()

    override suspend fun status(session: String): RemoteImport? = send("GET", "/$session", allowMissing = true)?.let(::snapshot)

    override suspend fun register(session: String, pages: List<ImportImage>, intent: com.menuapp.android.imageimport.ImportIntent?): RemoteImport {
        val manifest = JSONObject().put("pages", JSONArray(pages.map { image ->
            JSONObject().put("resourceId", image.id).put("source", image.source).put("mimeType", image.mime)
                .put("sizeBytes", image.size).put("width", image.width).put("height", image.height)
                .put("orientation", image.orientation).put("sha256", image.sha256)
                .put("addedAt", utcTimestamp(image.addedAt))
        }))
        intent?.let {
            manifest.put("intent", JSONObject().put("mode", it.mode).put("menuId", it.menuId).put("menuName", it.menuName))
        }
        return snapshot(requireNotNull(send("PUT", "/$session", manifest.toString().toRequestBody(JSON))))
    }

    override suspend fun upload(image: ImportImage, file: File, progress: (Long) -> Unit): RemoteImage {
        val body = object : RequestBody() {
            override fun contentType() = BINARY
            override fun contentLength() = image.size
            override fun writeTo(sink: BufferedSink) {
                file.inputStream().use { input ->
                    val buffer = ByteArray(64 * 1024)
                    var sent = 0L
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        sink.write(buffer, 0, count)
                        sent += count
                        progress(sent)
                    }
                }
            }
        }
        return page(requireNotNull(send("PUT", "/${image.sessionId}/pages/${image.id}", body, image.sha256)))
    }

    override suspend fun cancel(session: String) {
        send("DELETE", "/$session")
    }

    private suspend fun send(
        verb: String, path: String, body: RequestBody? = null, hash: String? = null, allowMissing: Boolean = false,
    ): JSONObject? = suspendCancellableCoroutine { continuation ->
        val request = Request.Builder().url("http://127.0.0.1:18080/api/v1/imports$path")
            .header("Authorization", "Bearer $token").method(verb, body)
        if (hash != null) request.header("X-Content-SHA256", hash)
        val call = http.newCall(request.build())
        continuation.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                continuation.resumeWithException(networkIssue())
            }

            override fun onResponse(call: Call, response: Response) {
                response.use {
                    try {
                        val payload = it.body?.string().orEmpty()
                        if (allowMissing && it.code == 404) {
                            continuation.resume(null)
                        } else if (it.isSuccessful) {
                            continuation.resume(if (payload.isEmpty()) JSONObject() else JSONObject(payload))
                        } else {
                            val message = runCatching { JSONObject(payload).optString("message").ifBlank { null } }.getOrNull()
                            continuation.resumeWithException(ImportIssue(message ?: "导入服务不可用，请检查连接后重试。",
                                transient = it.code >= 500))
                        }
                    } catch (_: IOException) {
                        continuation.resumeWithException(networkIssue())
                    } catch (_: JSONException) {
                        continuation.resumeWithException(ImportIssue("导入服务响应未核验，请重试。", transient = true))
                    }
                }
            }
        })
    }

    private fun snapshot(data: JSONObject): RemoteImport = decode {
        val pages = data.getJSONArray("pages")
        RemoteImport(data.getString("status"), List(pages.length()) { page(pages.getJSONObject(it)) })
    }

    private fun page(data: JSONObject): RemoteImage = decode {
        RemoteImage(data.getString("resourceId"), data.getString("sha256"),
            if (data.isNull("assetId")) null else data.getString("assetId"), data.getBoolean("uploaded"))
    }

    private inline fun <T> decode(block: () -> T): T = try { block() } catch (_: JSONException) {
        throw ImportIssue("导入服务状态未核验，请重试。", transient = true)
    }

    private fun utcTimestamp(ms: Long) = java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", java.util.Locale.ROOT)
        .apply { timeZone = java.util.TimeZone.getTimeZone("UTC") }.format(java.util.Date(ms))

    private fun networkIssue() = ImportIssue("连接中断或超时，联网后可重试。", transient = true)

    private companion object {
        val JSON = "application/json; charset=utf-8".toMediaType()
        val BINARY = "application/octet-stream".toMediaType()
    }
}
