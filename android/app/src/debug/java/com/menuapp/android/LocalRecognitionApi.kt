package com.menuapp.android

import com.menuapp.android.menu.minorPrice
import com.menuapp.android.menu.yuanValue
import com.menuapp.android.menu.ComponentChoice
import com.menuapp.android.recognition.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

internal fun createRecognitionApi(): RecognitionApi? =
    BuildConfig.LOCAL_MENU_TOKEN.takeIf(String::isNotBlank)?.let(::LocalRecognitionApi)

private class LocalRecognitionApi(private val token: String) : RecognitionApi {
    private val http = OkHttpClient.Builder().callTimeout(10, TimeUnit.SECONDS).followRedirects(false)
        .retryOnConnectionFailure(false).build()
    private val saveHttp = http.newBuilder().callTimeout(60, TimeUnit.SECONDS).build()

    override suspend fun recent(): List<RecentRecognition> = result("GET", "/tasks").rows("tasks").map {
        RecentRecognition(it.getString("id"), it.getString("client_session_id"), it.text("menu_name"),
            it.getString("status"), it.getInt("candidate_count"), it.getString("created_at"), it.optBoolean("menu_deleted"))
    }

    override suspend fun find(session: String) = send("GET", "/imports/$session", missing = true)?.let(::job)
    override suspend fun start(session: String) = job(result("PUT", "/imports/$session"))
    override suspend fun status(id: String) = job(result("GET", "/$id"))
    override suspend fun retry(id: String) = job(result("POST", "/$id/retry"))
    override suspend fun cancel(id: String) = job(result("POST", "/$id/cancel"))
    override suspend fun review(id: String) = reviewData(result("GET", "/$id/review"))
    override suspend fun addManual(task: String, id: String, page: Int) =
        reviewData(result("POST", "/$task/review/manual", obj("id" to id, "pageNumber" to page)))

    override suspend fun edit(task: String, item: ReviewItem, action: String, form: ReviewForm?) =
        reviewData(result("PUT", "/$task/review/${item.id}", obj("version" to item.version, "action" to action,
            "edit" to form?.let(::formJson))))

    override suspend fun confirm(task: String, items: List<ReviewItem>) =
        reviewData(result("POST", "/$task/confirm", obj("items" to selection(items))))

    override suspend fun attach(task: String, item: ReviewItem, target: String, kind: String, name: String, extra: String) =
        reviewData(result("POST", "/$task/review/${item.id}/add-on", obj("version" to item.version, "targetId" to target,
            "targetKind" to kind, "name" to name, "extraMinor" to minorPrice(extra))))

    override suspend fun save(task: String, items: List<ReviewItem>, keepDuplicates: Boolean, confirmAndSave: Boolean,
        menuName: String?): RecognitionSave {
        val data = result("POST", "/$task/save", obj("items" to selection(items), "keepDuplicates" to keepDuplicates,
            "confirmAndSave" to confirmAndSave, "menuName" to menuName))
        return RecognitionSave(data.getString("menuId"), data.strings("productIds"))
    }

    private fun selection(items: List<ReviewItem>) = JSONArray(items.map { obj("id" to it.id, "version" to it.version) })

    private suspend fun result(method: String, route: String, body: JSONObject? = null) =
        requireNotNull(send(method, route, body))

    private suspend fun send(method: String, route: String, body: JSONObject? = null, missing: Boolean = false): JSONObject? =
        withContext(Dispatchers.IO) {
            val request = Request.Builder().url("http://127.0.0.1:18080/api/v1/recognition$route")
                .header("Authorization", "Bearer $token")
                .method(method, if (method == "GET") null else body?.toString().orEmpty().toRequestBody("application/json".toMediaType()))
                .build()
            try {
                val client = if (route.endsWith("/save")) saveHttp else http
                client.newCall(request).execute().use { response ->
                    if (missing && response.code == 404) return@withContext null
                    val parsed = response.body?.string()?.takeIf(String::isNotBlank)?.let(::JSONObject) ?: JSONObject()
                    if (!response.isSuccessful) {
                        throw RecognitionIssue(parsed.text("message") ?: "识别服务未启用或暂不可用。", parsed.text("code"))
                    }
                    parsed
                }
            } catch (_: IOException) {
                throw RecognitionIssue("连接中断或超时。重新打开任务可核对服务端状态。")
            } catch (_: JSONException) {
                throw RecognitionIssue("识别服务响应异常。")
            }
        }

    private fun job(data: JSONObject): RecognitionJob {
        val task = data.getJSONObject("task")
        return RecognitionJob(task.getString("id"), task.getString("status"), task.text("provider_kind"), data.rows("pages").map {
            RecognitionPage(it.getInt("page_no"), it.getString("status"), it.optBoolean("retryable"), it.text("error_code"),
                it.text("semantic_provider"), it.text("semantic_status"))
        }, task.text("provider_name"), task.text("target_menu_id"), task.text("menu_name"), task.optBoolean("creates_menu"), task.optBoolean("menu_deleted"))
    }

    private fun reviewData(data: JSONObject) = RecognitionReview(job(data), data.rows("items").map { row ->
        ReviewItem(row.getString("id"), row.getLong("version"), row.getString("state"), row.getString("raw_name"),
            row.text("category_hint"), row.getString("sales_hint"), row.strings("reasons"), row.getInt("page_no"),
            row.getString("import_resource_id"), row.rows("candidates").map { price ->
                CandidatePrice(price.getString("id"), price.getString("raw_text"), price.long("amount_minor"),
                    price.text("billing_unit"), price.text("price_role").orEmpty(), price.text("suggested_spec"),
                    price.text("pairing_reason").orEmpty(), price.optDouble("confidence").takeUnless(Double::isNaN))
            }, form(row.getJSONObject("edit")), row.optBoolean("reviewed"), row.rows("source_spans").map { it.getString("raw_text") },
            row.rows("relation_hints").map {
                val details = it.optJSONObject("details")
                ReviewRelation(it.getString("kind"), it.getString("rawText"), it.strings("evidenceIds"), details?.text("targetId"),
                    details?.text("targetKind"), details?.text("targetName"), details?.optBoolean("pending") == true)
            }, row.optBoolean("bulk_ready"))
    }, data.rows("categories").associate { it.getString("id") to it.getString("name") },
        data.rows("component_products").map { product ->
            ComponentChoice(product.getString("id"), product.getString("name"),
                product.rows("skus").map { it.getString("id") to it.getString("name") })
        }, data.rows("attachment_products").associate { it.getString("id") to it.getString("name") },
        data.rows("unassigned_spans").map { UnassignedSpan(it.getInt("page_no"), it.getString("raw_text"), it.getString("id")) })

    private fun form(data: JSONObject): ReviewForm {
        val portion = data.optJSONObject("portion")
        val details = data.optJSONObject("details")
        return ReviewForm(data.getString("name"), data.text("categoryId"), data.getString("mode"), data.text("unit").orEmpty(),
            yuanValue(data.long("amount")), data.text("candidateId"), data.rows("skus").map { row ->
                ReviewSkuForm(row.getString("name"), row.getString("unit"), yuanValue(row.long("amount")),
                    row.text("candidateId"), row.optBoolean("confirmed"))
            }, data.optBoolean("draftOnly"), portion?.text("content").orEmpty(),
            portion?.text("quantity").orEmpty(), portion?.text("unit").orEmpty(),
            data.text("salesUnit").orEmpty(),
            data.rows("combo").map { ReviewComponentForm(it.text("productId"), it.text("quantity").orEmpty(),
                yuanValue(it.long("extraMinor")), it.text("skuId")) },
            data.rows("optionGroups").map { group ->
                ReviewOptionGroupForm(group.getString("name"), group.getInt("minSelect").toString(), group.getInt("maxSelect").toString(),
                    group.rows("options").map { ReviewOptionForm(it.getString("name"), yuanValue(it.long("extraMinor")), it.text("sourceItemId")) },
                    group.optBoolean("generatedForAddOns"))
            }, details?.text("ingredients").orEmpty(), details?.text("portion").orEmpty(), data.text("description").orEmpty())
    }

    private fun formJson(form: ReviewForm): JSONObject {
        val portion = if (form.portionContent.isNotBlank() || form.portionQuantity.isNotBlank() || form.portionUnit.isNotBlank()) {
            val amount = form.portionQuantity.trim()
            if (amount.isNotEmpty() && !amount.matches(Regex("[0-9]{1,12}(\\.[0-9]{1,6})?"))) throw RecognitionIssue("请填写有效份量。")
            obj("content" to form.portionContent, "quantity" to amount.toBigDecimalOrNull(), "unit" to form.portionUnit)
        } else null
        return obj("name" to form.name, "categoryId" to form.categoryId, "mode" to form.mode,
            "unit" to form.unit.ifBlank { null }, "amount" to minorPrice(form.amount), "candidateId" to form.candidateId,
            "draftOnly" to form.draftOnly, "portion" to portion, "salesUnit" to form.salesUnit.trim().ifEmpty { null },
            "details" to obj("ingredients" to form.ingredients, "portion" to form.productPortion),
            "description" to form.description,
            "combo" to JSONArray(form.combo.map {
                val quantity = it.quantity.trim()
                if (quantity.isNotEmpty() && !quantity.matches(Regex("[0-9]{1,12}(\\.[0-9]{1,6})?"))) {
                    throw RecognitionIssue("请填写合法的套餐份数。")
                }
                obj("productId" to it.productId, "skuId" to it.skuId, "quantity" to quantity.toBigDecimalOrNull(), "extraMinor" to minorPrice(it.extra))
            }), "optionGroups" to JSONArray(form.optionGroups.map { group ->
                obj("name" to group.name,
                    "minSelect" to (group.min.toIntOrNull() ?: throw RecognitionIssue("请填写最少选择数量。")),
                    "maxSelect" to (group.max.toIntOrNull() ?: throw RecognitionIssue("请填写最多选择数量。")),
                    "generatedForAddOns" to group.generatedForAddOns,
                    "options" to JSONArray(group.options.map {
                        obj("name" to it.name, "extraMinor" to minorPrice(it.extra), "sourceItemId" to it.sourceItemId)
                    }))
            }), "skus" to JSONArray(form.skus.map {
                obj("name" to it.name, "unit" to it.unit, "amount" to minorPrice(it.amount),
                    "candidateId" to it.candidateId, "confirmed" to it.confirmed)
            }))
    }

    private fun obj(vararg pairs: Pair<String, Any?>) = JSONObject().apply {
        pairs.forEach { (name, value) -> put(name, value ?: JSONObject.NULL) }
    }
    private fun JSONObject.text(key: String) = if (isNull(key)) null else getString(key)
    private fun JSONObject.long(key: String) = if (isNull(key)) null else getLong(key)
    private fun JSONObject.rows(key: String) = optJSONArray(key)?.let { a -> List(a.length()) { a.getJSONObject(it) } }.orEmpty()
    private fun JSONObject.strings(key: String) = optJSONArray(key)?.let { a -> List(a.length()) { a.getString(it) } }.orEmpty()
}
