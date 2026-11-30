package com.menuapp.backend.recognition

import com.menuapp.backend.menu.CentralPriceRules
import com.menuapp.backend.menu.MenuRepository
import com.menuapp.backend.menu.MenuScope
import com.menuapp.backend.menu.invalid
import java.math.BigDecimal
import java.util.Locale
import java.util.UUID

data class ReviewComboItem(
    val productId: UUID?, val quantity: BigDecimal?, val skuId: UUID? = null, val extraMinor: Long? = null,
)
data class ReviewOption(val name: String, val extraMinor: Long?)
data class ReviewOptionGroup(
    val name: String, val minSelect: Int = 0, val maxSelect: Int = 1, val options: List<ReviewOption> = emptyList(),
)

internal class ReviewRelations(private val repo: MenuRepository) {
    fun components(scope: MenuScope) = repo.rows("""
        SELECT jsonb_build_object('id',id,'name',name) FROM product
        WHERE ${MenuRepository.menuFilter} AND state='active'
        ORDER BY name,id LIMIT 500
    """.trimIndent(), scope.parameters)

    fun validate(scope: MenuScope, edit: ReviewEdit, confirming: Boolean) {
        if (edit.combo.size > 30 || edit.optionGroups.size > 10 || edit.optionGroups.any { group ->
                group.name.length > 120 || group.options.size > 30 || group.options.any { it.name.length > 120 }
            }) invalid("套餐最多 30 项，自选组最多 10 组，每组最多 30 项。")
        edit.combo.forEach { component ->
            CentralPriceRules.validate(component.extraMinor)
            component.quantity?.let {
                if (it.signum() <= 0 || it.scale() > 6 || it.precision() - it.scale() > 12) invalid("套餐份数不合法。")
            }
            component.productId?.let { id ->
                if (repo.product(scope, id).path("state").asText() != "active") invalid("请选择已启用的中央菜品。")
                component.skuId?.let { sku ->
                    val exists = repo.db.queryForObject("""
                        SELECT EXISTS (SELECT 1 FROM product_sku WHERE ${MenuRepository.scopeFilter}
                            AND product_id=:product AND id=:sku AND active)
                    """.trimIndent(), scope.parameters + mapOf("product" to id, "sku" to sku), Boolean::class.java)
                    if (exists != true) invalid("组成规格必须属于选中的菜品。")
                }
            } ?: run { if (component.skuId != null) invalid("请先选择组成菜品。") }
            if (confirming && (component.productId == null || component.quantity == null || component.extraMinor == null)) {
                invalid("请确认每个套餐组成的菜品、份数和加价，无加价请填 0。")
            }
        }
        edit.optionGroups.forEach { group ->
            group.options.forEach { CentralPriceRules.validate(it.extraMinor) }
            if (confirming && (group.name.isBlank() || group.minSelect < 0 ||
                    group.maxSelect !in maxOf(1, group.minSelect)..group.options.size ||
                    group.options.any { it.name.isBlank() || it.extraMinor == null } ||
                    group.options.map { key(it.name) }.distinct().size != group.options.size)) {
                invalid("请确认自选组名称、选项数量及每项加价，无加价请填 0。")
            }
        }
        if (confirming && (edit.combo.map { it.productId to it.skuId }.distinct().size != edit.combo.size ||
                edit.optionGroups.map { key(it.name) }.distinct().size != edit.optionGroups.size)) {
            invalid("套餐组成或自选组不能重复。")
        }
    }

    // Runs inside the same locked menu transaction as product creation and the review receipt.
    fun save(scope: MenuScope, product: UUID, edit: ReviewEdit) {
        val args = scope.parameters + ("product" to product)
        if (edit.combo.isNotEmpty()) {
            val combo = UUID.randomUUID()
            repo.db.update("""
                INSERT INTO combo (id,merchant_id,store_id,menu_id,product_id,name)
                VALUES (:id,:merchant,:store,:menu,:product,:name)
            """.trimIndent(), args + mapOf("id" to combo, "name" to edit.name.trim()))
            edit.combo.forEach {
                repo.db.update("""
                    INSERT INTO combo_item (id,merchant_id,store_id,menu_id,combo_id,combo_product_id,
                        component_product_id,component_sku_id,quantity,extra_minor)
                    VALUES (:id,:merchant,:store,:menu,:combo,:product,:part,:sku,:quantity,:extra)
                """.trimIndent(), args + mapOf("id" to UUID.randomUUID(), "combo" to combo, "part" to it.productId,
                    "sku" to it.skuId, "quantity" to it.quantity, "extra" to it.extraMinor))
            }
            rule(args, "combo")
        }
        edit.optionGroups.forEach { group ->
            val id = UUID.randomUUID()
            repo.db.update("""
                INSERT INTO option_group (id,merchant_id,store_id,menu_id,product_id,name,required,min_select,max_select)
                VALUES (:id,:merchant,:store,:menu,:product,:name,:required,:min,:max)
            """.trimIndent(), args + mapOf("id" to id, "name" to group.name.trim(), "required" to (group.minSelect > 0),
                "min" to group.minSelect, "max" to group.maxSelect))
            group.options.forEach {
                repo.db.update("""
                    INSERT INTO option_item (id,merchant_id,store_id,group_id,name,extra_minor)
                    VALUES (:id,:merchant,:store,:group,:name,:extra)
                """.trimIndent(), args + mapOf("id" to UUID.randomUUID(), "group" to id, "name" to it.name.trim(), "extra" to it.extraMinor))
            }
        }
        if (edit.optionGroups.isNotEmpty()) rule(args, "options")
    }

    private fun rule(args: Map<String, Any?>, kind: String) {
        repo.db.update("""
            INSERT INTO sale_rule (id,merchant_id,store_id,product_id,kind,confirmed_by,confirmed_at)
            VALUES (:id,:merchant,:store,:product,:kind,:actor,now())
        """.trimIndent(), args + mapOf("id" to UUID.randomUUID(), "kind" to kind))
    }

    private fun key(name: String) = name.trim().lowercase(Locale.ROOT)
}
