package com.menuapp.android.imageimport

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.menuapp.android.createImportApi
import java.io.File
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext

internal data class RemoteImage(val id: String, val sha256: String, val assetId: String?, val uploaded: Boolean)
internal data class RemoteImport(val state: String, val pages: List<RemoteImage>)

internal interface ImportApi {
    suspend fun status(session: String): RemoteImport?
    suspend fun register(session: String, pages: List<ImportImage>, intent: ImportIntent?): RemoteImport
    suspend fun upload(image: ImportImage, file: File, progress: (Long) -> Unit): RemoteImage
    suspend fun cancel(session: String)
}

internal fun queueImport(context: Context, id: String) {
    val request = OneTimeWorkRequestBuilder<ImportUploadWorker>()
        .setInputData(workDataOf("session" to id))
        .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
        .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 10, TimeUnit.SECONDS)
        .build()
    WorkManager.getInstance(context).enqueueUniqueWork("menu-import-$id", ExistingWorkPolicy.KEEP, request)
}

class ImportUploadWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val id = inputData.getString("session") ?: return@withContext Result.failure()
        val store = ImportStore.get(applicationContext)
        val session = store.session(id) ?: return@withContext Result.success()
        if (!session.queued) return@withContext Result.success()
        val api = createImportApi() ?: return@withContext Result.failure()
        if (session.state == ImportStatus.CANCELED) {
            return@withContext try {
                api.cancel(id)
                store.setSession(id, ImportStatus.CANCELED, false)
                Result.success()
            } catch (_: ImportIssue) { Result.retry() }
        }
        if (!store.claimUpload(id)) return@withContext Result.retry()
        val uploads = store.images(id)
        var retry = false
        var warning: String? = null
        try {
            val snapshot = api.status(id) ?: api.register(id, uploads, session.intent)
            applyImportSnapshot(store, id, uploads, snapshot)
            for (image in store.images(id)) {
                if (image.state == "UPLOADED") continue
                val file = store.imageFile(image.id)
                if (!store.isAvailable(image)) {
                    store.markPage(id, image.id, "FAILED", error = "本地原图丢失或不完整，请新建导入。")
                    continue
                }
                store.markPage(id, image.id, "UPLOADING")
                try {
                    val remote = api.upload(image, file) { sent ->
                        store.progress.update { it + (id to ImageProgress(id, image.id, sent, image.size)) }
                    }
                    confirm(store, image, remote)
                } catch (failure: ImportIssue) {
                    val check = try {
                        api.status(id)?.pages?.firstOrNull { it.id == image.id }
                    } catch (_: ImportIssue) { null }
                    if (check != null && check.uploaded && check.assetId != null && check.sha256 == image.sha256) {
                        confirm(store, image, check)
                    } else {
                        store.markPage(id, image.id, "FAILED", error = failure.message)
                        retry = retry || failure.transient
                    }
                } finally {
                    store.progress.update { it - id }
                }
            }
        } catch (failure: ImportIssue) {
            retry = failure.transient
            warning = failure.message
            store.images(id).filter { it.state != "UPLOADED" }.forEach {
                store.markPage(id, it.id, "FAILED", error = failure.message)
            }
        } finally {
            store.progress.update { it - id }
        }
        val count = store.images(id).count { it.state == "UPLOADED" }
        val autoRetry = retry && runAttemptCount < 1
        val state = when {
            warning == null && count == uploads.size && count > 0 -> ImportStatus.UPLOADED
            count > 0 -> ImportStatus.PARTIAL_FAILED
            else -> ImportStatus.UPLOAD_FAILED
        }
        store.setSession(id, state, autoRetry && state != ImportStatus.UPLOADED, warning)
        if (autoRetry && state != ImportStatus.UPLOADED) Result.retry() else Result.success()
    }
}

internal fun applyImportSnapshot(
    store: ImportStore, id: String, images: List<ImportImage>, remote: RemoteImport, resetPending: Boolean = true,
) {
    if (remote.state == "CANCELED") throw ImportIssue("服务端导入任务已取消。")
    if (images.map { it.id to it.sha256 } != remote.pages.map { it.id to it.sha256 }) {
        throw ImportIssue("服务端图片清单与本地不一致。")
    }
    images.zip(remote.pages).forEach { (image, result) ->
        if (result.uploaded) confirm(store, image, result)
        else if (resetPending) store.markPage(id, image.id, "PENDING")
        else if (image.state == "UPLOADED") {
            store.markPage(id, image.id, "FAILED", error = "服务端原图未通过核实。")
        }
    }
}

private fun confirm(store: ImportStore, image: ImportImage, remote: RemoteImage) {
    if (!remote.uploaded || remote.sha256 != image.sha256 || remote.id != image.id || remote.assetId == null) {
        throw ImportIssue("服务端图片状态未核验，请重试。", transient = true)
    }
    store.markPage(image.sessionId, image.id, "UPLOADED", remote.assetId)
}
