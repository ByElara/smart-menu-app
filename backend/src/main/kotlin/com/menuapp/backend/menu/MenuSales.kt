package com.menuapp.backend.menu

import com.fasterxml.jackson.databind.JsonNode
import java.util.UUID

internal class MenuSales(private val repo: MenuRepository) {
    private val db get() = repo.db
    private val scoped = MenuRepository.scopeFilter
    private val menu = MenuRepository.menuFilter

    fun components(scope: MenuScope) = repo.rows("""
        SELECT jsonb_build_object('id', p.id, 'name', p.name, 'skus', COALESCE((
            SELECT jsonb_agg(jsonb_build_object('id', s.id, 'name', s.name) ORDER BY s.name, s.id)
            FROM product_sku s WHERE s.product_id=p.id AND s.active AND NOT s.implicit_default
        ), '[]'::jsonb))
        FROM product p WHERE p.merchant_id=:merchant AND p.store_id=:store AND p.menu_id=:menu AND p.state='active'
          AND NOT EXISTS (SELECT 1 FROM combo c WHERE c.product_id=p.id)
        ORDER BY p.name,p.id
    """.trimIndent(), scope.parameters)

    /** Returns false when incomplete relationships must remain in the editor draft. */
    fun save(scope: MenuScope, product: UUID, input: SalesStructureInput, current: Map<String, Any?>, draft: Boolean, currentOnly: Boolean = false): Boolean {
        val combo = input.combo
        val groups = input.optionGroups
        val parts = combo?.items.orEmpty()
        if (parts.size > 30 || groups.size > 10 || groups.any { it.items.size > 30 }) {
            invalid("套餐最多 30 项，自选最多 10 组，每组最多 30 项。")
        }
        val oldCombo = current["combo"] as? JsonNode
        val oldParts = oldCombo?.path("items").rows().associateBy { it.uuid("id") }
        @Suppress("UNCHECKED_CAST")
        val oldGroups = (current["option_groups"] as? List<JsonNode>).orEmpty().associateBy { it.uuid("id") }
        val args = scope.parameters + ("product" to product)

        val submittedGroups = combo?.groups
        val oldComboGroups = oldCombo?.path("groups").rows().associateBy { it.uuid("id") }
        if (submittedGroups != null) {
            if (submittedGroups.size > 10 || submittedGroups.map { it.key }.distinct().size != submittedGroups.size ||
                submittedGroups.mapNotNull { it.id }.distinct().size != submittedGroups.count { it.id != null } ||
                submittedGroups.any { it.id != null && it.id !in oldComboGroups }) invalid("套餐组无效或重复。")
            uniqueNames(submittedGroups.map { it.name }, "套餐组")
            val byKey = submittedGroups.associateBy { it.key }
            if (parts.any { it.groupKey !in byKey }) invalid("请为每个套餐子项选择组。")
            submittedGroups.forEach { group ->
                val members = parts.filter { it.groupKey == group.key && it.replacesKey == null }
                if (!validName(group.name) || group.key.isBlank() || group.kind !in setOf("fixed","optional") ||
                    group.minSelect < 0 || group.maxSelect < group.minSelect || group.maxSelect > members.size ||
                    members.isEmpty() || group.kind == "fixed" && (group.minSelect != members.size || group.maxSelect != members.size) ||
                    members.count { it.defaultSelected } > group.maxSelect) invalid("套餐组的选择数量或默认项无效。")
            }
        }

        val partIds = parts.map { it.id ?: UUID.randomUUID() }
        val keys = parts.mapIndexed { index, item -> item.key?.takeIf(String::isNotBlank) ?: partIds[index].toString() }
        val partsByKey = keys.zip(parts).toMap()
        val idsByKey = keys.zip(partIds).toMap()
        val groupIds = groups.mapNotNull { it.id }
        if (keys.distinct().size != keys.size || partIds.distinct().size != partIds.size || groupIds.distinct().size != groupIds.size) {
            invalid("套餐组成或自选组不能重复。")
        }
        if (groupIds.any { it !in oldGroups } || parts.any { it.id != null && it.id !in oldParts }) missing()

        if (combo != null && oldCombo == null && exists("""
            SELECT EXISTS (SELECT FROM combo_item WHERE $menu AND component_product_id=:product)
        """, args)) invalid("已作为套餐组成的菜品不能再设为套餐。")
        var complete = combo == null || (validName(combo.name) && parts.any { it.replacesKey == null })
        parts.forEachIndexed { index, part ->
            validateQuantity(part.quantity, "套餐数量")
            CentralPriceRules.validate(part.extraMinor)
            part.replacesKey?.let { key ->
                val target = partsByKey[key]
                if (key == keys[index] || target == null || target.replacesKey != null || submittedGroups != null && target.groupKey != part.groupKey) {
                    invalid("替换项必须指向同一套餐中的基础组成项。")
                }
            }
            val componentId = part.productId
            if (componentId == null) {
                if (part.skuId != null) invalid("请先选择组成菜品。")
            } else {
                if (componentId == product) invalid("套餐不能包含自身。")
                val stored = part.id?.let(oldParts::get)
                val sameReference = stored != null && stored.uuid("component_product_id") == componentId &&
                    stored.uuid("component_sku_id") == part.skuId
                val component = repo.product(scope, componentId)
                val activeSku = part.skuId == null || exists("""
                    SELECT EXISTS (SELECT FROM product_sku WHERE $scoped AND product_id=:part AND id=:sku AND active)
                """, args + mapOf("part" to componentId, "sku" to part.skuId))
                val nested = exists("SELECT EXISTS (SELECT FROM combo WHERE $menu AND product_id=:part)", args + ("part" to componentId))
                if (component["state"].asText() != "active" || !activeSku || nested) {
                    if (!sameReference) invalid("请选择本门店已启用的非套餐菜品及其有效规格。")
                    complete = false
                }
            }
            if (componentId == null || part.quantity == null || part.extraMinor == null) complete = false
        }

        uniqueNames(groups.map { it.name }, "自选组")
        val retained = groups.flatMap { group ->
            val oldItems = group.id?.let(oldGroups::get)?.path("items").rows().mapNotNull { it.uuid("id") }.toSet()
            val ids = group.items.mapNotNull { it.id }
            if (ids.distinct().size != ids.size) invalid("选项不能重复。")
            if (ids.any { it !in oldItems }) missing()
            uniqueNames(group.items.map { it.name }, "组内选项")
            group.items.forEach { CentralPriceRules.validate(it.extraMinor) }
            val min = group.minSelect
            val max = group.maxSelect
            if (min != null && min < 0 || max != null && max < 0 || min != null && max != null && min > max) {
                invalid("最少选择数量须介于零和最多选择数量之间。")
            }
            if (!validName(group.name) || min == null || max == null || group.required && min == 0 ||
                max > group.items.count { it.active } || group.items.count { it.defaultSelected && it.active } > max ||
                group.items.any { !validName(it.name) || it.extraMinor == null }) complete = false
            ids
        }.toSet()
        val removed = oldGroups.values.flatMap { it.path("items").rows() }.mapNotNull { it.uuid("id") }.filterNot { it in retained }
        if (!currentOnly) removed.forEach { option ->
            if (exists("""
                SELECT EXISTS (SELECT FROM menu_revision r WHERE $menu AND r.state='saved'
                    AND (r.snapshot->'option_items') @> CAST(:item AS jsonb))
            """, args + ("item" to """[{"id":"$option"}]"""))) {
                invalid("已用于正式菜单修订的选项不能删除，请停用并调整选择数量。")
            }
        }
        if (!complete) {
            if (!draft) invalid("请补全套餐组成与加价，或检查自选组名称、必选设置和启用项数量。也可以保存草稿。")
            return false
        }

        saveCombo(args, oldCombo, combo, partIds, idsByKey)
        saveOptions(args, oldGroups, groups)
        mark(args, "combo", combo != null)
        mark(args, "options", groups.isNotEmpty())
        return true
    }

    private fun saveCombo(args: Map<String, Any?>, old: JsonNode?, combo: ComboInput?, ids: List<UUID>, keys: Map<String, UUID>) {
        if (old == null && combo == null) return
        val id = old?.uuid("id") ?: UUID.randomUUID()
        val parent = args + ("combo" to id)
        val removed = old?.path("items").rows().mapNotNull { it.uuid("id") }.filterNot { it in ids }
        if (removed.isNotEmpty()) {
            val removeArgs = parent + ("removed" to removed)
            db.update("UPDATE combo_item SET replaces_item_id=NULL WHERE $menu AND combo_id=:combo AND replaces_item_id IN (:removed)", removeArgs)
            db.update("DELETE FROM combo_item WHERE $menu AND combo_id=:combo AND id IN (:removed)", removeArgs)
        }
        if (combo == null) {
            db.update("DELETE FROM combo_group WHERE $menu AND combo_id=:combo", parent)
            db.update("DELETE FROM combo WHERE $menu AND id=:combo", parent)
            return
        }
        db.update("""
            INSERT INTO combo (id,merchant_id,store_id,menu_id,product_id,name)
            VALUES (:combo,:merchant,:store,:menu,:product,:name)
            ON CONFLICT (id) DO UPDATE SET name=EXCLUDED.name,updated_at=now(),version=combo.version+1
            WHERE combo.name IS DISTINCT FROM EXCLUDED.name
        """.trimIndent(), parent + ("name" to combo.name?.trim()))
        val submittedGroups = combo.groups
        val idsByGroupKey = submittedGroups.orEmpty().mapIndexed { index, group ->
            val groupId = group.id ?: UUID.randomUUID()
            db.update("""
                INSERT INTO combo_group(id,merchant_id,store_id,menu_id,combo_id,combo_product_id,
                    name,kind,min_select,max_select,sort_order)
                VALUES (:group,:merchant,:store,:menu,:combo,:product,:name,:kind,:min,:max,:orderIndex)
                ON CONFLICT(id) DO UPDATE SET name=EXCLUDED.name,kind=EXCLUDED.kind,
                    min_select=EXCLUDED.min_select,max_select=EXCLUDED.max_select,sort_order=EXCLUDED.sort_order
            """.trimIndent(), parent + mapOf("group" to groupId, "name" to group.name.trim(), "kind" to group.kind,
                "min" to group.minSelect, "max" to group.maxSelect, "orderIndex" to index))
            group.key to groupId
        }.toMap()
        val oldItems = old?.path("items").rows().associateBy { it.uuid("id") }
        combo.items.indices.sortedBy { combo.items[it].replacesKey != null }.forEach { index ->
            val item = combo.items[index]
            db.update("""
                INSERT INTO combo_item (id,merchant_id,store_id,menu_id,combo_id,combo_product_id,
                    component_product_id,component_sku_id,quantity,extra_minor,replaces_item_id,group_id,default_selected)
                VALUES (:id,:merchant,:store,:menu,:combo,:product,:part,:sku,:quantity,:extra,:replaces,:group,:selected)
                ON CONFLICT (id) DO UPDATE SET component_product_id=EXCLUDED.component_product_id,
                    component_sku_id=EXCLUDED.component_sku_id,quantity=EXCLUDED.quantity,extra_minor=EXCLUDED.extra_minor,
                    replaces_item_id=EXCLUDED.replaces_item_id,group_id=EXCLUDED.group_id,
                    default_selected=EXCLUDED.default_selected,updated_at=now(),version=combo_item.version+1
            """.trimIndent(), parent + mapOf("id" to ids[index], "part" to item.productId, "sku" to item.skuId,
                "quantity" to item.quantity, "extra" to item.extraMinor, "replaces" to item.replacesKey?.let(keys::get),
                "group" to if (submittedGroups == null) oldItems[item.id]?.uuid("group_id") else idsByGroupKey[item.groupKey],
                "selected" to (item.defaultSelected || submittedGroups == null && oldItems[item.id]?.path("default_selected")?.asBoolean() == true)))
        }
        if (submittedGroups != null) {
            val obsolete = old?.path("groups").rows().mapNotNull { it.uuid("id") }.filterNot { it in idsByGroupKey.values }
            if (obsolete.isNotEmpty()) db.update("DELETE FROM combo_group WHERE $menu AND combo_id=:combo AND id IN (:ids)",
                parent + ("ids" to obsolete))
        }
    }

    private fun saveOptions(args: Map<String, Any?>, oldGroups: Map<UUID?, JsonNode>, groups: List<OptionGroupInput>) {
        val keep = groups.mapNotNull { it.id }.toSet()
        oldGroups.keys.filterNot { it in keep }.forEach { id ->
            val values = args + ("group" to id)
            db.update("DELETE FROM option_item WHERE $scoped AND group_id=:group", values)
            db.update("DELETE FROM option_group WHERE $menu AND id=:group", values)
        }
        groups.filter { it.id != null && it.name?.trim() != oldGroups[it.id]?.path("name")?.asText() }.forEach {
            temporaryName("option_group", args + ("id" to it.id))
        }
        groups.forEach { group ->
            val id = group.id ?: UUID.randomUUID()
            val values = args + ("group" to id)
            db.update("""
                INSERT INTO option_group (id,merchant_id,store_id,menu_id,product_id,name,required,min_select,max_select)
                VALUES (:group,:merchant,:store,:menu,:product,:name,:required,:min,:max)
                ON CONFLICT (id) DO UPDATE SET name=EXCLUDED.name,required=EXCLUDED.required,
                    min_select=EXCLUDED.min_select,max_select=EXCLUDED.max_select,updated_at=now(),version=option_group.version+1
            """.trimIndent(), values + mapOf("name" to group.name?.trim(), "required" to group.required,
                "min" to group.minSelect, "max" to group.maxSelect))
            val previous = oldGroups[group.id]?.path("items").rows().associateBy { it.uuid("id") }
            val submitted = group.items.mapNotNull { it.id }.toSet()
            val removed = previous.keys.filterNot { it in submitted }
            if (removed.isNotEmpty()) db.update("DELETE FROM option_item WHERE $scoped AND group_id=:group AND id IN (:removed)",
                values + ("removed" to removed))
            group.items.filter { it.id != null && it.name?.trim() != previous[it.id]?.path("name")?.asText() }.forEach {
                temporaryName("option_item", values + ("id" to it.id))
            }
            group.items.forEach { item ->
                db.update("""
                    INSERT INTO option_item (id,merchant_id,store_id,group_id,name,extra_minor,active,default_selected)
                    VALUES (:id,:merchant,:store,:group,:name,:extra,:active,:selected)
                    ON CONFLICT (id) DO UPDATE SET name=EXCLUDED.name,extra_minor=EXCLUDED.extra_minor,
                        active=EXCLUDED.active,default_selected=EXCLUDED.default_selected,updated_at=now(),version=option_item.version+1
                """.trimIndent(), values + mapOf("id" to (item.id ?: UUID.randomUUID()), "name" to item.name?.trim(),
                    "extra" to item.extraMinor, "active" to item.active, "selected" to item.defaultSelected))
            }
        }
    }

    private fun temporaryName(table: String, args: Map<String, Any?>) {
        db.update("UPDATE $table SET name=:temporary WHERE $scoped AND id=:id", args + ("temporary" to UUID.randomUUID().toString()))
    }

    private fun mark(args: Map<String, Any?>, kind: String, present: Boolean) {
        val params = args + ("kind" to kind)
        if (present) db.update("""
            INSERT INTO sale_rule (id,merchant_id,store_id,product_id,kind,confirmed_by,confirmed_at)
            VALUES (:id,:merchant,:store,:product,:kind,:actor,now())
            ON CONFLICT (product_id,sku_id,kind) DO NOTHING
        """.trimIndent(), params + ("id" to UUID.randomUUID()))
        else db.update("DELETE FROM sale_rule WHERE $scoped AND product_id=:product AND sku_id IS NULL AND kind=:kind", params)
    }

    private fun exists(sql: String, args: Map<String, Any?>) = db.queryForObject(sql.trimIndent(), args, Boolean::class.java) == true
    private fun validName(name: String?) = !name.isNullOrBlank() && name.trim().length <= 120

    private fun uniqueNames(names: List<String?>, label: String) {
        val normalized = names.mapNotNull { it?.trim()?.takeIf(String::isNotEmpty)?.lowercase() }
        if (normalized.distinct().size != normalized.size) invalid("$label 名称不能重复。")
    }

    private fun JsonNode?.rows(): List<JsonNode> = if (this != null && isArray) toList() else emptyList()
    private fun JsonNode.uuid(key: String): UUID? = get(key)?.takeUnless(JsonNode::isNull)?.asText()?.let(UUID::fromString)
}
