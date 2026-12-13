package com.menuapp.android

import com.menuapp.android.menu.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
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

private class LocalMenuRepository(private val token: String, private val menuId: String? = null,
    private val client: OkHttpClient = OkHttpClient.Builder().callTimeout(7, TimeUnit.SECONDS).followRedirects(false)
        .retryOnConnectionFailure(false).build(),
) : MenuRepository {
    override fun forMenu(id: String?) = LocalMenuRepository(token, id, client)

    override suspend fun menus(): List<MenuListItem> = request("GET", "/menus", directory = true) { data ->
        data.array("menus").map { row ->
            MenuListItem(row.getString("id"), row.getString("name"), row.getInt("product_count"), row.getInt("category_count"))
        }
    }

    override suspend fun copyMenu(id: String, name: String): String =
        request("POST", "/menus/$id/copy", json("name" to name), directory = true) { it.getString("id") }

    override suspend fun deleteMenu(id: String) {
        send("DELETE", "/menus/$id", null, directory = true)
    }

    override suspend fun overview(): MenuSummary = request("GET") { data ->
        val menu = data.getJSONObject("menu")
        MenuSummary(menu.getLong("version"), data.array("categories").map(::category),
            data.array("products").map { row ->
                val mode = row.getString("mode")
                val measured = mode == "measured"
                val amount = row.optionalLong(if (measured) "confirmed_portion_price" else "amount_minor")
                ProductRow(row.getString("id"), row.getString("name"), productCategories(row),
                    if (measured) "fixed" else mode, row.getString("state"), amount,
                    if (measured) amount else row.optionalLong("max_amount_minor"), row.getInt("sku_count"), row.optBoolean("is_combo"), row.optionalString("main_photo_id"))
            }, menu.getString("id"), menu.getString("name"))
    }

    override suspend fun detail(id: String): ProductDetail = request("GET", "/products/$id", decode = ::detail)

    override suspend fun components(): List<ComponentChoice> = request("GET", "/products/components") { data ->
        data.array("products").map {
            ComponentChoice(it.getString("id"), it.getString("name"),
                it.array("skus").map { sku -> sku.getString("id") to sku.getString("name") })
        }
    }

    override suspend fun saveCategory(category: Category?, name: String, sortOrder: Int?): Category {
        val body = json("name" to name, "sortOrder" to sortOrder, "expectedVersion" to category?.version)
        return if (category == null) request("POST", "/categories", body, ::category)
        else request("PUT", "/categories/${category.id}", body, ::category)
    }

    override suspend fun archiveCategory(category: Category) {
        request("POST", "/categories/${category.id}/archive", json("expectedVersion" to category.version)) { Unit }
    }

    override suspend fun addProductsToCategory(categoryId: String, productIds: Set<String>) =
        request("POST", "/categories/$categoryId/products", json("productIds" to JSONArray(productIds.toList()))) {
            CategoryAssignment(it.getInt("added"), it.getInt("alreadyAssigned"))
        }

    private fun productCategories(row: JSONObject) = if (row.has("categories")) {
        row.array("categories").map { ProductCategory(it.getString("id"), it.getString("name")) }
    } else {
        val id = row.optionalString("category_id")
        val name = row.optionalString("category_name")
        if (id != null && name != null) listOf(ProductCategory(id, name)) else emptyList()
    }

    override suspend fun saveProduct(form: ProductForm, draft: Boolean): ProductDetail {
        val flat = form.mode != "variant"
        val specs = if (flat) emptyList() else form.skus.map { sku ->
            json("id" to sku.id, "name" to sku.name, "billingUnit" to sku.unit,
                "amountMinor" to minorPrice(sku.price), "active" to sku.active)
        }
        val body = json("name" to form.name, "categoryId" to form.categoryId, "description" to form.description,
            "details" to json("ingredients" to form.ingredients, "portion" to form.productPortion),
            "categoryIds" to JSONArray(form.categoryIds), "currentOnly" to true,
            "mode" to form.mode, "billingUnit" to form.unit.takeIf { flat },
            "amountMinor" to if (flat) minorPrice(form.price) else null, "skus" to JSONArray(specs),
            "measured" to form.measured.takeIf { form.mode == "measured" }?.let {
                json("quantity" to quantity(it.quantity), "quantityUnit" to it.quantityUnit,
                    "salesUnit" to it.salesUnit, "priceMinor" to minorPrice(it.price), "confirmed" to it.confirmed)
            },
            "structure" to encodeSales(form.sales),
            "saveAsDraft" to draft, "expectedVersion" to form.version)
        return form.id?.let { request("PUT", "/products/$it", body, ::detail) }
            ?: request("POST", "/products", body, ::detail)
    }

    override suspend fun archiveProduct(detail: ProductDetail) {
        request("POST", "/products/${detail.form.id}/archive",
            json("expectedVersion" to detail.form.version, "acknowledgeOnSale" to detail.onSale)) { Unit }
    }

    override suspend fun photos(product: String) = request("GET", "/products/$product/photos", decode = ::readPhotos)

    override suspend fun photoBytes(product: String, photo: String) = send("GET", "/products/$product/photos/$photo", null)

    override suspend fun addPhoto(product: String, jpeg: ByteArray): List<ProductPhoto> =
        readPhotos(JSONObject(send("POST", "/products/$product/photos",
            jpeg.toRequestBody("image/jpeg".toMediaType())).decodeToString()))

    override suspend fun reorderPhotos(product: String, ids: List<String>) =
        request("PUT", "/products/$product/photos", json("ids" to JSONArray(ids)), decode = ::readPhotos)

    override suspend fun removePhoto(product: String, id: String) =
        request("DELETE", "/products/$product/photos/$id", decode = ::readPhotos)

    private fun readPhotos(data: JSONObject) = data.array("photos").map {
        ProductPhoto(it.getString("id"), it.getInt("position"), it.optBoolean("legacy"), it.optionalString("content_type"))
    }

    private fun category(data: JSONObject) = Category(data.getString("id"), data.getString("name"),
        data.getInt("sort_order"), data.optInt("product_count"), data.getLong("version"))

    private fun detail(data: JSONObject): ProductDetail {
        val row = data.getJSONObject("product")
        val prices = data.array("reference_prices")
        val rule = data.array("sale_rules").firstOrNull { it.getString("kind") == "measured" && it.isNull("sku_id") }
        val sourceId = rule?.optionalString("source_price_id")
        val fixed = prices.firstOrNull { sourceId != null && it.getString("id") == sourceId }
            ?: prices.firstOrNull { it.isNull("sku_id") }
        val confirmed = data.array("skus").map { sku ->
            val id = sku.getString("id")
            val unit = sku.optionalString("billing_unit").orEmpty()
            val price = prices.firstOrNull { it.optionalString("sku_id") == id && it.optionalString("billing_unit") == unit }
            SkuForm(id, sku.getString("name"), unit, yuanValue(price?.optionalLong("amount_minor")), sku.getBoolean("active"), price?.optionalString("status"))
        }
        val drafts = data.array("draft_skus").map { sku ->
            SkuForm(name = sku.optionalString("name").orEmpty(), unit = sku.optionalString("billingUnit").orEmpty(),
                price = yuanValue(sku.optionalLong("amountMinor")), active = sku.getBoolean("active"), draft = true)
        }
        val links = data.array("platform_links")
        val measured = if (rule == null) MeasuredForm() else MeasuredForm(
            quantity = rule.optionalString("portion_quantity").orEmpty(),
            quantityUnit = rule.optionalString("portion_unit").orEmpty(),
            salesUnit = rule.optionalString("portion_sales_unit").orEmpty(),
            price = yuanValue(rule.optionalLong("portion_price_minor")),
            confirmed = rule.optionalString("confirmed_at") != null && rule.optionalString("portion_sales_unit") != null &&
                sourceId != null && fixed?.optionalString("id") == sourceId && fixed.optionalString("status") == "confirmed")
        val mode = data.getString("mode")
        val portionUnit = rule?.optionalString("portion_sales_unit")?.takeIf { rule.optionalString("confirmed_at") != null }
        val portionPrice = rule?.optionalLong("portion_price_minor")?.takeIf { portionUnit != null }
        val durable = readSales(data, draft = false)
        val salesDraft = data.optJSONObject("sales_draft")
        return ProductDetail(ProductForm(row.getString("id"), row.getLong("version"), row.getString("name"),
            row.optionalString("category_id"), row.optionalString("description").orEmpty(), if (mode == "measured") "fixed" else mode,
            if (mode == "measured") portionUnit.orEmpty() else fixed?.optionalString("billing_unit").orEmpty(),
            yuanValue(if (mode == "measured") portionPrice else fixed?.optionalLong("amount_minor")), confirmed + drafts, measured,
            if (salesDraft == null) durable else readSales(salesDraft, draft = true, durable),
            row.optionalString("ingredients").orEmpty(), row.optionalString("portion_description").orEmpty(),
            productCategories(data).map { it.id }),
            row.getString("state"), links.isNotEmpty(), links.any { it.getString("observed_state") == "on_sale" },
            if (mode == "measured") (if (portionPrice == null) "missing" else "confirmed") else fixed?.optionalString("status"),
            salesDraft != null, productCategories(if (data.has("categories")) data else row), readPhotos(data),
            data.optJSONObject("default_sku")?.optionalString("id"), measuredProduct = mode == "measured")
    }

    private fun encodeSales(sales: SalesForm) = json(
        "combo" to sales.combo?.let { combo ->
            json("name" to combo.name, "groups" to combo.groups.takeIf { it.isNotEmpty() }?.let { groups ->
                JSONArray(groups.map { group ->
                    val fixedCount = combo.items.count { it.groupKey == group.key && it.replacesKey == null }
                    json("id" to group.id, "key" to group.key, "name" to group.name,
                        "kind" to group.kind,
                        "minSelect" to if (group.kind == "fixed") fixedCount else choiceCount(group.min),
                        "maxSelect" to if (group.kind == "fixed") fixedCount else choiceCount(group.max))
                })
            }, "items" to JSONArray(combo.items.map {
                json("id" to it.id, "key" to it.key, "productId" to it.productId, "skuId" to it.skuId,
                    "quantity" to quantity(it.quantity), "extraMinor" to minorPrice(it.extra), "replacesKey" to it.replacesKey,
                    "groupKey" to it.groupKey, "defaultSelected" to it.defaultSelected)
            }))
        },
        "optionGroups" to JSONArray(sales.options.map { group ->
            json("id" to group.id, "name" to group.name, "required" to group.required,
                "minSelect" to choiceCount(group.min), "maxSelect" to choiceCount(group.max),
                "items" to JSONArray(group.items.map {
                    json("id" to it.id, "name" to it.name, "extraMinor" to minorPrice(it.extra), "active" to it.active, "defaultSelected" to it.defaultSelected)
                }))
        }),
    )

    private fun readSales(data: JSONObject, draft: Boolean, durable: SalesForm = SalesForm()): SalesForm {
        val combo = data.optJSONObject("combo")?.let { node ->
            ComboForm(node.optionalString("name").orEmpty(), node.array("items").map { part ->
                val id = part.optionalString("id")
                val stored = durable.combo?.items?.firstOrNull { it.id == id }
                ComboPartForm(
                    key = part.optionalString("key") ?: id ?: java.util.UUID.randomUUID().toString(), id = id,
                    productId = part.optionalString(if (draft) "productId" else "component_product_id"),
                    skuId = part.optionalString(if (draft) "skuId" else "component_sku_id"),
                    productName = part.optionalString("component_name") ?: stored?.productName.orEmpty(),
                    skuName = part.optionalString("component_sku_name") ?: stored?.skuName.orEmpty(),
                    quantity = part.optionalString("quantity").orEmpty(),
                    extra = yuanValue(part.optionalLong(if (draft) "extraMinor" else "extra_minor")),
                    replacesKey = part.optionalString(if (draft) "replacesKey" else "replaces_item_id"),
                    available = part.optBoolean("available", stored?.available ?: true),
                    groupKey = part.optionalString(if (draft) "groupKey" else "group_id"),
                    defaultSelected = part.optBoolean(if (draft) "defaultSelected" else "default_selected"),
                )
            }, node.array("groups").map { group ->
                val id = group.optionalString("id")
                ComboGroupForm(group.optionalString("key") ?: requireNotNull(id), id,
                    group.getString("name"), group.getString("kind"),
                    group.optionalString(if (draft) "minSelect" else "min_select").orEmpty(),
                    group.optionalString(if (draft) "maxSelect" else "max_select").orEmpty())
            })
        }
        return SalesForm(combo, data.array(if (draft) "optionGroups" else "option_groups").map { group ->
            val id = group.optionalString("id")
            val saved = durable.options.firstOrNull { it.id == id }
            OptionGroupForm(id, group.optionalString("name").orEmpty(), group.optBoolean("required"),
                group.optionalString(if (draft) "minSelect" else "min_select").orEmpty(),
                group.optionalString(if (draft) "maxSelect" else "max_select").orEmpty(), group.array("items").map { item ->
                    val itemId = item.optionalString("id")
                    OptionForm(itemId, item.optionalString("name").orEmpty(),
                        yuanValue(item.optionalLong(if (draft) "extraMinor" else "extra_minor")), item.getBoolean("active"),
                        item.optBoolean("used_in_saved_revision", saved?.items?.firstOrNull { it.id == itemId }?.used ?: false),
                        item.optBoolean(if (draft) "defaultSelected" else "default_selected"))
                })
        })
    }

    private fun quantity(value: String): String? {
        val trimmed = value.trim()
        if (trimmed.isEmpty()) return null
        if (!trimmed.matches(Regex("[0-9]{1,12}(\\.[0-9]{1,6})?")) || trimmed.toBigDecimal().signum() <= 0) {
            throw MenuRequestException("数量须大于零，最多六位小数。")
        }
        return trimmed
    }

    private fun choiceCount(value: String): Int? =
        value.trim().takeIf(String::isNotEmpty)?.let { it.toIntOrNull() ?: throw MenuRequestException("选择数量须为整数。") }

    private suspend fun <T> request(method: String, path: String = "", body: JSONObject? = null,
        decode: (JSONObject) -> T): T = request(method, path, body, directory = false, decode = decode)

    private suspend fun <T> request(
        method: String, path: String = "", body: JSONObject? = null, directory: Boolean, decode: (JSONObject) -> T,
    ): T = try {
        decode(JSONObject(send(method, path, body?.toString()?.toRequestBody("application/json; charset=utf-8".toMediaType()),
            directory).decodeToString()))
    } catch (_: JSONException) {
        throw MenuRequestException("中央菜单服务响应异常，请刷新后重试。")
    }

    private suspend fun send(method: String, path: String, body: okhttp3.RequestBody?, directory: Boolean = false): ByteArray =
        withContext(Dispatchers.IO) {
        try {
            val url = ("http://127.0.0.1:18080/api/v1" + if (directory) path else "/menu$path").toHttpUrl()
            val scoped = if (!directory && menuId != null) url.newBuilder().addQueryParameter("menuId", menuId).build() else url
            val request = Request.Builder().url(scoped)
                .header("Authorization", "Bearer $token")
                .method(method, body).build()
            client.newCall(request).execute().use { response ->
                val payload = response.body?.bytes() ?: ByteArray(0)
                if (!response.isSuccessful) {
                    val explanation = runCatching { JSONObject(payload.decodeToString()).optionalString("message") }.getOrNull()
                    throw MenuRequestException(explanation ?: "中央菜单服务暂不可用，请稍后重试。")
                }
                payload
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
