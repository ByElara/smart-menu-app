package com.menuapp.backend.menu

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.node.JsonNodeFactory
import java.util.UUID

internal class MenuCopy(private val repo: MenuRepository) {
    private val db get() = repo.db

    fun copy(scope: MenuScope, target: UUID, saved: Boolean) {
        val args = scope.parameters + ("target" to target)
        db.jdbcOperations.execute("""
            CREATE TEMPORARY TABLE menu_copy_ids (
                kind text NOT NULL, old_id uuid NOT NULL, new_id uuid NOT NULL, PRIMARY KEY(kind, old_id)
            ) ON COMMIT DROP
        """.trimIndent())
        db.update("""
            INSERT INTO menu_copy_ids(kind,old_id,new_id)
                SELECT 'menu_category', p.id, gen_random_uuid() FROM menu_category p WHERE p.menu_id=:menu
                UNION ALL
                SELECT 'product', p.id, gen_random_uuid() FROM product p WHERE p.menu_id=:menu
                UNION ALL
                SELECT 'product_sku', p.id, gen_random_uuid() FROM product_sku p WHERE p.product_id IN (SELECT id FROM product WHERE menu_id=:menu)
                UNION ALL
                SELECT 'reference_price', p.id, gen_random_uuid() FROM reference_price p WHERE p.product_id IN (SELECT id FROM product WHERE menu_id=:menu)
                UNION ALL
                SELECT 'sale_rule', p.id, gen_random_uuid() FROM sale_rule p WHERE p.product_id IN (SELECT id FROM product WHERE menu_id=:menu)
                UNION ALL
                SELECT 'combo', p.id, gen_random_uuid() FROM combo p WHERE p.menu_id=:menu
                UNION ALL
                SELECT 'combo_group', p.id, gen_random_uuid() FROM combo_group p WHERE p.menu_id=:menu
                UNION ALL
                SELECT 'combo_item', p.id, gen_random_uuid() FROM combo_item p WHERE p.menu_id=:menu
                UNION ALL
                SELECT 'option_group', p.id, gen_random_uuid() FROM option_group p WHERE p.menu_id=:menu
                UNION ALL
                SELECT 'option_item', p.id, gen_random_uuid() FROM option_item p WHERE p.group_id IN (SELECT id FROM option_group WHERE menu_id=:menu)
                UNION ALL
                SELECT 'product_photo', p.id, gen_random_uuid() FROM product_photo p WHERE p.menu_id=:menu
        """.trimIndent(), args)
        db.update("""
            INSERT INTO menu_category (id, merchant_id, store_id, menu_id, name, sort_order, archived_at)
            SELECT mapped.new_id, :merchant, :store, :target, p.name, p.sort_order, p.archived_at
            FROM menu_category p JOIN menu_copy_ids mapped ON mapped.kind='menu_category' AND mapped.old_id=p.id
        """.trimIndent(), args)
        db.update("""
            INSERT INTO product (id, merchant_id, store_id, menu_id, name, description, state, archived_at, ingredients, portion_description,
                    category_id, image_asset_id)
            SELECT mapped.new_id, :merchant, :store, :target, p.name, p.description, p.state, p.archived_at, p.ingredients,
                    p.portion_description,
                    (SELECT new_id FROM menu_copy_ids WHERE kind = 'menu_category' AND old_id = p.category_id),
                    CASE WHEN ${MenuRepository.legacyPhotoPredicate} THEN p.image_asset_id END
            FROM product p JOIN menu_copy_ids mapped ON mapped.kind='product' AND mapped.old_id=p.id
        """.trimIndent(), args)
        db.update("""
            INSERT INTO product_sku (id, merchant_id, store_id, name, billing_unit, active, confirmed_by, confirmed_at, implicit_default,
                    product_id)
            SELECT mapped.new_id, :merchant, :store, p.name, p.billing_unit, p.active, p.confirmed_by, p.confirmed_at,
                    p.implicit_default, (SELECT new_id FROM menu_copy_ids WHERE kind = 'product' AND old_id = p.product_id)
            FROM product_sku p JOIN menu_copy_ids mapped ON mapped.kind='product_sku' AND mapped.old_id=p.id
        """.trimIndent(), args)
        db.update("""
            INSERT INTO reference_price (id, merchant_id, store_id, amount_minor, currency, billing_unit, status, confirmed_by, confirmed_at,
                    product_id, sku_id)
            SELECT mapped.new_id, :merchant, :store, p.amount_minor, p.currency, p.billing_unit, p.status,
                    p.confirmed_by, p.confirmed_at,
                    (SELECT new_id FROM menu_copy_ids WHERE kind = 'product' AND old_id = p.product_id),
                    (SELECT new_id FROM menu_copy_ids WHERE kind = 'product_sku' AND old_id = p.sku_id)
            FROM reference_price p JOIN menu_copy_ids mapped ON mapped.kind='reference_price' AND mapped.old_id=p.id
        """.trimIndent(), args)
        db.update("""
            INSERT INTO sale_rule (id, merchant_id, store_id, kind, portion_quantity, portion_unit, portion_price_minor,
                    portion_currency, confirmed_by, confirmed_at, portion_sales_unit, product_id, sku_id, source_price_id)
            SELECT mapped.new_id, :merchant, :store, p.kind, p.portion_quantity, p.portion_unit, p.portion_price_minor,
                    p.portion_currency, p.confirmed_by, p.confirmed_at, p.portion_sales_unit,
                    (SELECT new_id FROM menu_copy_ids WHERE kind = 'product' AND old_id = p.product_id),
                    (SELECT new_id FROM menu_copy_ids WHERE kind = 'product_sku' AND old_id = p.sku_id),
                    (SELECT new_id FROM menu_copy_ids WHERE kind = 'reference_price' AND old_id = p.source_price_id)
            FROM sale_rule p JOIN menu_copy_ids mapped ON mapped.kind='sale_rule' AND mapped.old_id=p.id
        """.trimIndent(), args)
        db.update("""
            INSERT INTO combo (id, merchant_id, store_id, menu_id, name, product_id)
            SELECT mapped.new_id, :merchant, :store, :target, p.name,
                    (SELECT new_id FROM menu_copy_ids WHERE kind = 'product' AND old_id = p.product_id)
            FROM combo p JOIN menu_copy_ids mapped ON mapped.kind='combo' AND mapped.old_id=p.id
        """.trimIndent(), args)
        db.update("""
            INSERT INTO combo_group (id, merchant_id, store_id, menu_id, name, kind, min_select, max_select, sort_order, combo_id, combo_product_id)
            SELECT mapped.new_id, :merchant, :store, :target, p.name, p.kind, p.min_select, p.max_select, p.sort_order,
                    (SELECT new_id FROM menu_copy_ids WHERE kind = 'combo' AND old_id = p.combo_id),
                    (SELECT new_id FROM menu_copy_ids WHERE kind = 'product' AND old_id = p.combo_product_id)
            FROM combo_group p JOIN menu_copy_ids mapped ON mapped.kind='combo_group' AND mapped.old_id=p.id
        """.trimIndent(), args)
        db.update("""
            INSERT INTO combo_item (id, merchant_id, store_id, menu_id, quantity, extra_minor, currency, default_selected, combo_id,
                    combo_product_id, component_product_id, component_sku_id, replaces_item_id, group_id)
            SELECT mapped.new_id, :merchant, :store, :target, p.quantity, p.extra_minor, p.currency, p.default_selected,
                    (SELECT new_id FROM menu_copy_ids WHERE kind = 'combo' AND old_id = p.combo_id),
                    (SELECT new_id FROM menu_copy_ids WHERE kind = 'product' AND old_id = p.combo_product_id),
                    (SELECT new_id FROM menu_copy_ids WHERE kind = 'product' AND old_id = p.component_product_id),
                    (SELECT new_id FROM menu_copy_ids WHERE kind = 'product_sku' AND old_id = p.component_sku_id),
                    (SELECT new_id FROM menu_copy_ids WHERE kind = 'combo_item' AND old_id = p.replaces_item_id),
                    (SELECT new_id FROM menu_copy_ids WHERE kind = 'combo_group' AND old_id = p.group_id)
            FROM combo_item p JOIN menu_copy_ids mapped ON mapped.kind='combo_item' AND mapped.old_id=p.id
        """.trimIndent(), args)
        db.update("""
            INSERT INTO option_group (id, merchant_id, store_id, menu_id, name, required, min_select, max_select, product_id)
            SELECT mapped.new_id, :merchant, :store, :target, p.name, p.required, p.min_select, p.max_select,
                    (SELECT new_id FROM menu_copy_ids WHERE kind = 'product' AND old_id = p.product_id)
            FROM option_group p JOIN menu_copy_ids mapped ON mapped.kind='option_group' AND mapped.old_id=p.id
        """.trimIndent(), args)
        db.update("""
            INSERT INTO option_item (id, merchant_id, store_id, name, extra_minor, currency, active, default_selected, group_id)
            SELECT mapped.new_id, :merchant, :store, p.name, p.extra_minor, p.currency, p.active, p.default_selected,
                    (SELECT new_id FROM menu_copy_ids WHERE kind = 'option_group' AND old_id = p.group_id)
            FROM option_item p JOIN menu_copy_ids mapped ON mapped.kind='option_item' AND mapped.old_id=p.id
        """.trimIndent(), args)
        db.update("""
            INSERT INTO product_photo (id, merchant_id, store_id, menu_id, position, content_type, sha256, content, product_id)
            SELECT mapped.new_id, :merchant, :store, :target, p.position, p.content_type, p.sha256, p.content,
                    (SELECT new_id FROM menu_copy_ids WHERE kind = 'product' AND old_id = p.product_id)
            FROM product_photo p JOIN menu_copy_ids mapped ON mapped.kind='product_photo' AND mapped.old_id=p.id
        """.trimIndent(), args)
        db.update("""
            INSERT INTO product_category_link (merchant_id,store_id,menu_id,product_id,category_id)
            SELECT :merchant,:store,:target,p.new_id,c.new_id FROM product_category_link m
            JOIN menu_copy_ids p ON p.kind='product' AND p.old_id=m.product_id
            JOIN menu_copy_ids c ON c.kind='menu_category' AND c.old_id=m.category_id
            WHERE m.menu_id=:menu
        """.trimIndent(), args)
        val ids = db.jdbcOperations.query("SELECT old_id::text, new_id::text FROM menu_copy_ids") { row, _ ->
            row.getString(1) to row.getString(2)
        }.toMap()
        val drafts = remapDraft(repo.editorDrafts(scope), ids)
        val destination = scope.copy(menuId = target)
        repo.updateEditor(destination, drafts)
        repo.revision(destination, saved, drafts)
    }

    private fun remapDraft(node: JsonNode, ids: Map<String, String>): JsonNode {
        val factory = JsonNodeFactory.instance
        return when {
            node.isObject -> factory.objectNode().apply {
                node.fields().forEachRemaining { (key, value) ->
                    if (key != "sourceItemId" && key != "candidateId") {
                        set<JsonNode>(ids[key] ?: key, remapDraft(value, ids))
                    }
                }
            }
            node.isArray -> factory.arrayNode().apply { node.forEach { add(remapDraft(it, ids)) } }
            node.isTextual -> factory.textNode(ids[node.asText()] ?: node.asText())
            else -> node
        }
    }
}
