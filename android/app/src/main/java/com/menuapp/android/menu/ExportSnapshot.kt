package com.menuapp.android.menu

import java.util.Collections
import java.util.UUID

private fun <T> Collection<T>.frozen() = Collections.unmodifiableList(toList())

private fun AdaptationItem.freeze(): AdaptationItem {
    val form = detail.form
    val combo = form.sales.combo
    val sales = SalesForm(combo?.copy(items = combo.items.frozen(), groups = combo.groups.frozen()),
        form.sales.options.map { it.copy(items = it.items.frozen()) }.frozen())
    val frozen = detail.copy(form = form.copy(skus = form.skus.frozen(), sales = sales,
        categoryIds = form.categoryIds.frozen()), categories = detail.categories.frozen(), photos = detail.photos.frozen())
    val keys = skus.map(::binding)
    if (keys.distinct().size != keys.size || !keys.containsAll(priceBySku.keys))
        throw MenuRequestException("规格标识重复或已改变，请核对后重新适配。")
    return copy(detail = frozen, priceBySku = Collections.unmodifiableMap(skus.associate { sku ->
        val key = binding(sku)
        key to (priceBySku[key] ?: sku.price)
    }))
}

internal class ExportSnapshot(session: AdaptationState) {
    val adaptationSessionId = session.sessionId
    val generationId = UUID.randomUUID().toString()
    val source = session.source.copy(categories = session.source.categories.frozen(),
        products = session.source.products.map { it.copy(categories = it.categories.frozen()) }.frozen())
    val menuId = source.id
    val menuVersion = source.version
    val platform = session.platform
    val sourceSummary = "中央菜单 · ${source.name} · 版本 $menuVersion"
    val selected = Collections.unmodifiableSet(session.selected.toSet())
    val exported = session.checkItems.map { it.freeze() }.frozen()
    val reasons = Collections.unmodifiableMap(exported.associate { it.id to it.problems().frozen() })
    val included: List<AdaptationItem>

    init {
        if (exported.isEmpty()) throw MenuRequestException("请先选择商品。")
        val all = session.items.associateBy { it.id }
        if (all.size != session.items.size || all.keys != source.products.map { it.id }.toSet())
            throw MenuRequestException("中央商品集合不一致，请重新适配。")
        val rows = exported.associateByTo(linkedMapOf()) { it.id }
        val queue = java.util.ArrayDeque(exported)
        while (queue.isNotEmpty()) {
            queue.removeFirst().detail.form.sales.combo?.items.orEmpty().forEach { part ->
                val child = all[part.productId] ?: return@forEach
                if (child.id !in rows) {
                    val frozen = child.freeze()
                    rows[child.id] = frozen
                    queue.add(frozen)
                }
            }
        }
        included = rows.values.frozen()
    }
}
