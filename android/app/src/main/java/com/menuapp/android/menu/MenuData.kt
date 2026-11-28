package com.menuapp.android.menu

import java.math.BigDecimal

internal data class Category(val id: String, val name: String, val sortOrder: Int, val count: Int, val version: Long)
internal data class MenuSummary(val version: Long, val categories: List<Category>, val products: List<ProductRow>)
internal data class ProductRow(
    val id: String, val name: String, val categoryId: String?, val categoryName: String?,
    val mode: String, val state: String, val amount: Long?, val maximum: Long?, val skuCount: Int,
)

internal data class SkuForm(val id: String? = null, val name: String = "", val unit: String = "份",
    val price: String = "", val active: Boolean = true)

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
)

internal data class ProductDetail(
    val form: ProductForm,
    val state: String,
    val linked: Boolean,
    val onSale: Boolean,
    val priceStatus: String?,
)

internal interface MenuRepository {
    suspend fun overview(): MenuSummary
    suspend fun detail(id: String): ProductDetail
    suspend fun saveCategory(category: Category?, name: String, sortOrder: Int?): Category
    suspend fun archiveCategory(category: Category)
    suspend fun saveProduct(form: ProductForm, draft: Boolean): ProductDetail
    suspend fun archiveProduct(detail: ProductDetail)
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

internal fun saleMode(mode: String) = if (mode == "variant") "多规格" else "固定价"
