package com.menuapp.android

import com.menuapp.android.menu.*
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

internal fun createMenuRepository(): MenuRepository? =
    BuildConfig.LOCAL_MENU_TOKEN.takeIf { it.isNotBlank() }?.let(::LocalMenuRepository)

private class LocalMenuRepository(private val token: String) : MenuRepository {
    private val client = OkHttpClient.Builder().callTimeout(7, TimeUnit.SECONDS).followRedirects(false)
        .retryOnConnectionFailure(false).build()

    override suspend fun overview(): MenuSummary = request("GET") { data ->
        MenuSummary(data.getJSONObject("menu").getLong("version"), data.array("categories").map(::category),
            data.array("products").map { row ->
                ProductRow(row.getString("id"), row.getString("name"), row.optionalString("category_id"),
                    row.optionalString("category_name"), row.getString("mode"), row.getString("state"),
                    row.optionalLong("amount_minor"), row.optionalLong("max_amount_minor"), row.getInt("sku_count"))
            })
    }

    override suspend fun detail(id: String): ProductDetail = request("GET", "/products/$id", decode = ::detail)

    override suspend fun saveCategory(category: Category?, name: String, sortOrder: Int?): Category {
        val body = json("name" to name, "sortOrder" to sortOrder, "expectedVersion" to category?.version)
        return if (category == null) request("POST", "/categories", body, ::category)
        else request("PUT", "/categories/${category.id}", body, ::category)
    }

    override suspend fun archiveCategory(category: Category) {
        request("POST", "/categories/${category.id}/archive", json("expectedVersion" to category.version)) { Unit }
    }

    override suspend fun saveProduct(form: ProductForm, draft: Boolean): ProductDetail {
        val fixed = form.mode == "fixed"
        val specs = if (fixed) emptyList() else form.skus.map { sku ->
            json("id" to sku.id, "name" to sku.name, "billingUnit" to sku.unit,
                "amountMinor" to minorPrice(sku.price), "active" to sku.active)
        }
        val body = json("name" to form.name, "categoryId" to form.categoryId, "description" to form.description,
            "mode" to form.mode, "billingUnit" to form.unit.takeIf { fixed },
            "amountMinor" to if (fixed) minorPrice(form.price) else null, "skus" to JSONArray(specs),
            "saveAsDraft" to draft, "expectedVersion" to form.version)
        return form.id?.let { request("PUT", "/products/$it", body, ::detail) }
            ?: request("POST", "/products", body, ::detail)
    }

    override suspend fun archiveProduct(detail: ProductDetail) {
        request("POST", "/products/${detail.form.id}/archive",
            json("expectedVersion" to detail.form.version, "acknowledgeOnSale" to detail.onSale)) { Unit }
    }

    private fun category(data: JSONObject) = Category(data.getString("id"), data.getString("name"),
        data.getInt("sort_order"), data.optInt("product_count"), data.getLong("version"))

    private fun detail(data: JSONObject): ProductDetail {
        val row = data.getJSONObject("product")
        val prices = data.array("reference_prices")
        val fixed = prices.firstOrNull { it.isNull("sku_id") }
        val confirmed = data.array("skus").map { sku ->
            val id = sku.getString("id")
            val unit = sku.getString("billing_unit")
            val price = prices.firstOrNull { it.optionalString("sku_id") == id && it.optionalString("billing_unit") == unit }
            SkuForm(id, sku.getString("name"), unit, yuanValue(price?.optionalLong("amount_minor")), sku.getBoolean("active"))
        }
        val drafts = data.array("draft_skus").map { sku ->
            SkuForm(name = sku.optionalString("name").orEmpty(), unit = sku.optionalString("billingUnit").orEmpty(),
                price = yuanValue(sku.optionalLong("amountMinor")), active = sku.getBoolean("active"))
        }
        val links = data.array("platform_links")
        return ProductDetail(ProductForm(row.getString("id"), row.getLong("version"), row.getString("name"),
            row.optionalString("category_id"), row.optionalString("description").orEmpty(), data.getString("mode"),
            fixed?.optionalString("billing_unit") ?: "份", yuanValue(fixed?.optionalLong("amount_minor")), confirmed + drafts),
            row.getString("state"), links.isNotEmpty(), links.any { it.getString("observed_state") == "on_sale" },
            fixed?.optionalString("status"))
    }

    private suspend fun <T> request(
        method: String, path: String = "", body: JSONObject? = null, decode: (JSONObject) -> T,
    ): T = withContext(Dispatchers.IO) {
        try {
            val request = Request.Builder().url("http://127.0.0.1:18080/api/v1/menu$path")
                .header("Authorization", "Bearer $token")
                .method(method, body?.toString()?.toRequestBody("application/json; charset=utf-8".toMediaType())).build()
            client.newCall(request).execute().use { response ->
                val payload = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    val explanation = runCatching { JSONObject(payload).optionalString("message") }.getOrNull()
                    throw MenuRequestException(explanation ?: "中央菜单服务暂不可用，请稍后重试。")
                }
                decode(JSONObject(payload))
            }
        } catch (_: IOException) {
            throw MenuRequestException("无法连接本地后端，请重试。")
        } catch (_: JSONException) {
            throw MenuRequestException("中央菜单服务响应异常，请刷新后重试。")
        }
    }

    private fun JSONObject.array(field: String) = optJSONArray(field)?.let { rows ->
        List(rows.length()) { rows.getJSONObject(it) }
    }.orEmpty()

    private fun JSONObject.optionalString(field: String) = if (isNull(field)) null else getString(field)
    private fun JSONObject.optionalLong(field: String) = if (isNull(field)) null else getLong(field)
    private fun json(vararg fields: Pair<String, Any?>) = JSONObject().apply {
        fields.forEach { (name, value) -> put(name, value ?: JSONObject.NULL) }
    }
}
