package com.menuapp.android.menu

import java.math.BigDecimal
import java.math.RoundingMode

private val adjustmentNumber = Regex("[+-]?[0-9]{1,9}(\\.[0-9]{1,6})?")

internal data class AdaptationItem(val detail: ProductDetail, val priceBySku: Map<String, String> = emptyMap(), val targetCategory: String = "") {
    val id get() = requireNotNull(detail.form.id)
    val skus get() = detail.form.skus.ifEmpty { listOf(SkuForm(id = detail.defaultSkuId, name = "默认", unit = detail.form.unit, price = detail.form.price, priceStatus = detail.priceStatus)) }
    // Capture identity when a price is set. A later reorder cannot reassign a price.
    fun binding(sku: SkuForm) = if (detail.form.skus.isEmpty()) detail.defaultSkuId ?: "local-default" else sku.localKey
    val prices get() = skus.map { priceBySku[binding(it)] ?: it.price }
    fun priced(key: String, value: String) = copy(priceBySku = priceBySku + (key to value))
    fun problems(): List<String> = buildList {
        if (detail.form.name.isBlank()) add("商品名称缺失")
        if (detail.form.mode == "variant" && detail.form.skus.none {
                it.active && !it.draft && !it.id.isNullOrBlank() && it.id == detail.defaultSkuId
            }) add("缺少启用的默认 SKU")
        val rule = detail.form.measured
        if (detail.measuredProduct && (!rule.confirmed || rule.quantity.isBlank() ||
                rule.quantityUnit.isBlank() || rule.salesUnit.isBlank() || rule.price.isBlank()))
            add("计量规则不完整或未确认")
        if (detail.hasSalesDraft) add("销售规则草稿待确认")
        skus.forEachIndexed { index, sku ->
            when {
                sku.draft -> add("规格 ${index + 1} 为草稿")
                sku.id.isNullOrBlank() -> add("规格 ${index + 1} SKU 未确认")
                sku.price.isNotBlank() && sku.priceStatus != "confirmed" -> add("规格 ${index + 1} 价格待确认")
            }
            if (sku.name.isBlank()) add("规格 ${index + 1} 名称缺失")
            if (sku.unit.isBlank()) add("规格 ${index + 1} 单位缺失")
            try { if (minorPrice(priceBySku[binding(sku)] ?: sku.price) == null) add("规格 ${index + 1} 缺少售价") }
            catch (_: MenuRequestException) { add("规格 ${index + 1} 金额无效") }
        }
        if (detail.form.sales.combo != null) add("套餐平台表达待核实，请人工核对组成与引用")
        if (detail.form.sales.options.isNotEmpty()) add("口味与加料的平台表达待核实")
    }
    fun restore() = copy(priceBySku = emptyMap())
    fun adjusted(value: String, percent: Boolean): AdaptationItem {
        val input = value.trim()
        if (!adjustmentNumber.matches(input)) {
            throw MenuRequestException("请输入有效调整数值，负数表示下调。")
        }
        val delta = input.toBigDecimal()
        if (delta.abs() > BigDecimal("100000000")) throw MenuRequestException("调整数值过大。")
        return copy(priceBySku = skus.associateBy(::binding) { sku ->
            val base = minorPrice(sku.price) ?: return@associateBy ""
            val result = if (percent) BigDecimal.valueOf(base).multiply(BigDecimal.ONE + delta.movePointLeft(2))
                else BigDecimal.valueOf(base) + delta.movePointRight(2)
            if (result.signum() < 0) throw MenuRequestException("调整后售价为负数，请修改规则。")
            val price = result.setScale(0, RoundingMode.HALF_UP).movePointLeft(2).toPlainString()
            minorPrice(price)
            price
        })
    }
}

internal data class AdaptationState(
    val source: MenuSummary, val platform: String,
    val items: List<AdaptationItem>, val defaultSelected: Set<String>,
    val baseSelected: Set<String> = defaultSelected,
    val selectedCategories: Set<String> = fullySelectedCategories(items, defaultSelected),
    val included: Set<String> = emptySet(),
    val excluded: Set<String> = emptySet(),
    val checking: Boolean = false,
    val problemId: String? = null,
    val sessionId: String = java.util.UUID.randomUUID().toString(),
    val progress: String? = null,
    val saving: String? = null,
    val notice: String? = null,
    val export: ReferenceExportResult? = null,
) {
    fun canGenerate(menuId: String?) = checking && problemId == null && export == null &&
        progress == null && saving == null && menuId == source.id
    val menuName get() = source.name
    val selected: Set<String> get() = items.filter { item ->
        item.id !in excluded && (item.id in baseSelected || item.id in included ||
            item.detail.categories.any { it.id in selectedCategories })
    }.map { it.id }.toSet()

    val dirty: Boolean get() = selected != defaultSelected || items.any { item ->
        item.targetCategory.isNotEmpty() || item.prices.zip(item.skus).any { (price, sku) -> minorPrice(price) != minorPrice(sku.price) }
    }

    fun selectProduct(id: String, checked: Boolean) = if (checked) {
        copy(included = included + id, excluded = excluded - id)
    } else {
        copy(included = included - id, excluded = excluded + id)
    }

    fun selectCategory(id: String, checked: Boolean): AdaptationState {
        val members = items.filter { item -> item.detail.categories.any { it.id == id } }.map { it.id }.toSet()
        return if (checked) {
            copy(selectedCategories = selectedCategories + id, excluded = excluded - members)
        } else {
            copy(selectedCategories = selectedCategories - id, baseSelected = baseSelected - members)
        }
    }

    fun selectAll(ids: Set<String>) = copy(baseSelected = ids, selectedCategories = fullySelectedCategories(items, ids),
        included = emptySet(), excluded = emptySet())

    val checkItems: List<AdaptationItem> get() {
        val selectedIds = selected
        return items.filter { it.id in selectedIds || it.problems().isNotEmpty() }
    }
}

private fun fullySelectedCategories(items: List<AdaptationItem>, selected: Set<String>): Set<String> {
    val categories = items.flatMap { item -> item.detail.categories.map { it.id } }.toSet()
    val incompleteCategories = items.filterNot { it.id in selected }
        .flatMap { item -> item.detail.categories.map { it.id } }.toSet()
    return categories - incompleteCategories
}
