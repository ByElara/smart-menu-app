package com.menuapp.android.menu

import java.math.BigDecimal

internal data class Category(val id: String, val name: String, val sortOrder: Int, val count: Int, val version: Long)
internal data class MenuSummary(val version: Long, val categories: List<Category>, val products: List<ProductRow>,
    val id: String, val name: String)
internal data class MenuListItem(val id: String, val name: String, val productCount: Int, val categoryCount: Int)
internal data class ProductCategory(val id: String, val name: String)
internal data class CategoryAssignment(val added: Int, val alreadyAssigned: Int)
internal const val UNCATEGORIZED = "uncategorized"
internal data class ProductPhoto(val id: String, val position: Int, val legacy: Boolean = false, val contentType: String? = null)

internal data class ProductRow(
    val id: String, val name: String, val categories: List<ProductCategory>,
    val mode: String, val state: String, val amount: Long?, val maximum: Long?, val skuCount: Int,
    val isCombo: Boolean = false, val mainPhotoId: String? = null,
)

internal data class SkuForm(val id: String? = null, val name: String = "", val unit: String = "份",
    val price: String = "", val active: Boolean = true, val priceStatus: String? = null,
    val draft: Boolean = false) {
    // Session-only identity, excluded from data equality and repository payloads.
    val localKey = id?.takeIf { it.isNotBlank() } ?: "local-" + java.util.UUID.randomUUID()
}

internal data class ProductForm(
    val id: String? = null,
    val version: Long? = null,
    val name: String = "",
    val categoryId: String? = null,
    val description: String = "",
    val mode: String = "fixed",
    val unit: String = "份",
    val price: String = "",
    val skus: List<SkuForm> = emptyList(),
    val measured: MeasuredForm = MeasuredForm(),
    val sales: SalesForm = SalesForm(),
    val ingredients: String = "",
    val productPortion: String = "",
    val categoryIds: List<String> = emptyList(),
)

internal data class MeasuredForm(
    val quantity: String = "", val quantityUnit: String = "克", val salesUnit: String = "份",
    val price: String = "", val confirmed: Boolean = false,
)

internal data class SalesForm(val combo: ComboForm? = null, val options: List<OptionGroupForm> = emptyList())
internal data class ComboForm(val name: String = "", val items: List<ComboPartForm> = emptyList(),
    val groups: List<ComboGroupForm> = emptyList())
internal data class ComboGroupForm(val key: String = java.util.UUID.randomUUID().toString(), val id: String? = null,
    val name: String = "", val kind: String = "fixed", val min: String = "0", val max: String = "1")
internal data class ComboPartForm(
    val key: String = java.util.UUID.randomUUID().toString(), val id: String? = null,
    val productId: String? = null, val productName: String = "", val skuId: String? = null,
    val skuName: String = "", val quantity: String = "1", val extra: String = "0", val replacesKey: String? = null,
    val available: Boolean = true, val groupKey: String? = null, val defaultSelected: Boolean = false,
)
internal data class OptionGroupForm(
    val id: String? = null, val name: String = "", val required: Boolean = false,
    val min: String = "0", val max: String = "1", val items: List<OptionForm> = emptyList(),
)
internal data class OptionForm(
    val id: String? = null, val name: String = "", val extra: String = "0", val active: Boolean = true,
    val used: Boolean = false, val defaultSelected: Boolean = false,
)
internal data class ComponentChoice(val id: String, val name: String, val skus: List<Pair<String, String>>)

internal data class ProductDetail(
    val form: ProductForm,
    val state: String,
    val linked: Boolean,
    val onSale: Boolean,
    val priceStatus: String?,
    val hasSalesDraft: Boolean = false,
    val categories: List<ProductCategory> = emptyList(),
    val photos: List<ProductPhoto> = emptyList(),
    val defaultSkuId: String? = null,
    val measuredProduct: Boolean = false,
)

internal interface MenuRepository {
    fun forMenu(id: String?): MenuRepository
    suspend fun menus(): List<MenuListItem>
    suspend fun copyMenu(id: String, name: String): String
    suspend fun deleteMenu(id: String)
    suspend fun overview(): MenuSummary
    suspend fun detail(id: String): ProductDetail
    suspend fun components(): List<ComponentChoice>
    suspend fun saveCategory(category: Category?, name: String, sortOrder: Int?): Category
    suspend fun archiveCategory(category: Category)
    suspend fun addProductsToCategory(categoryId: String, productIds: Set<String>): CategoryAssignment
    suspend fun saveProduct(form: ProductForm, draft: Boolean): ProductDetail
    suspend fun archiveProduct(detail: ProductDetail)
    suspend fun photos(product: String): List<ProductPhoto>
    suspend fun photoBytes(product: String, photo: String): ByteArray
    suspend fun addPhoto(product: String, jpeg: ByteArray): List<ProductPhoto>
    suspend fun reorderPhotos(product: String, ids: List<String>): List<ProductPhoto>
    suspend fun removePhoto(product: String, id: String): List<ProductPhoto>
}

internal class MenuRequestException(message: String) : Exception(message)

internal fun minorPrice(value: String): Long? {
    val amount = value.trim()
    if (amount.isEmpty()) return null
    if (!amount.matches(Regex("[0-9]{1,14}(\\.[0-9]{1,2})?"))) {
        throw MenuRequestException("请填写有效金额，最多两位小数。")
    }
    return amount.toBigDecimal().movePointRight(2).longValueExact().also {
        if (it > 9_007_199_254_740_991) throw MenuRequestException("金额超出支持范围。")
    }
}

internal fun yuanValue(amount: Long?) = amount?.let { BigDecimal.valueOf(it, 2).stripTrailingZeros().toPlainString() }.orEmpty()

internal fun saleMode(mode: String) = when (mode) {
    "variant" -> "多规格"
    "measured" -> "称重/计量"
    else -> "固定价"
}
