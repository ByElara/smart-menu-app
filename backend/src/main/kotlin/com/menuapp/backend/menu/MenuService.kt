package com.menuapp.backend.menu

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Isolation
import org.springframework.transaction.annotation.Transactional
import java.util.UUID

@Service
@ConditionalOnProperty(name = ["menu.database.enabled"], havingValue = "true")
internal class MenuService(private val repo: MenuRepository, private val json: ObjectMapper) {
    private val db get() = repo.db
    private val sales = MenuSales(repo)

    @Transactional(readOnly = true)
    fun menus(scope: MenuScope) = repo.rows("""
        SELECT (to_jsonb(m) - 'current_editor_drafts') || jsonb_build_object(
            'product_count', (SELECT count(*) FROM product p
                WHERE p.menu_id=m.id AND p.state<>'archived'),
            'category_count', (SELECT count(*) FROM menu_category c
                WHERE c.menu_id=m.id AND c.archived_at IS NULL))
        FROM master_menu m WHERE m.merchant_id=:merchant AND m.store_id=:store AND m.deleted_at IS NULL
        ORDER BY m.updated_at DESC, m.id
    """.trimIndent(), scope.parameters)

    @Transactional
    fun createMenu(scope: MenuScope, proposedName: String): UUID {
        val id = UUID.randomUUID()
        db.update("""
            INSERT INTO master_menu(id,merchant_id,store_id,name) VALUES (:id,:merchant,:store,:name)
        """.trimIndent(), scope.parameters + mapOf("id" to id, "name" to name(proposedName, "菜单名称")))
        return id
    }

    @Transactional
    fun copyMenu(scope: MenuScope, source: UUID, requestedName: String?): UUID {
        val origin = scope.copy(menuId = source)
        val menu = repo.menu(origin, lock = true)
        val target = createMenu(scope, requestedName ?: menu.path("name").asText().take(116) + "（副本）")
        MenuCopy(repo).copy(origin, target, menu.path("state").asText() == "saved")
        return target
    }

    @Transactional
    fun deleteMenu(scope: MenuScope, id: UUID) {
        val updated = db.update("""
            UPDATE master_menu SET deleted_at=COALESCE(deleted_at, now())
            WHERE merchant_id=:merchant AND store_id=:store AND id=:id
        """.trimIndent(), scope.parameters + ("id" to id))
        if (updated != 1) missing()
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    fun overview(scope: MenuScope, category: UUID?, query: String, includeArchived: Boolean): Map<String, Any> {
        if (query.length > 120) invalid("搜索关键词最多 120 个字符。")
        if (category != null) repo.category(scope, category)
        return mapOf("menu" to repo.menu(scope), "categories" to repo.categories(scope, includeArchived),
            "products" to repo.products(scope, category, query.trim(), includeArchived))
    }

    @Transactional(readOnly = true)
    fun categories(scope: MenuScope, includeArchived: Boolean) = repo.categories(scope, includeArchived)

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    fun detail(scope: MenuScope, id: UUID) = repo.detail(scope, id)

    @Transactional(readOnly = true)
    fun components(scope: MenuScope) = sales.components(scope)

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    fun candidates(scope: MenuScope, id: UUID) = repo.candidates(scope, id)

    @Transactional
    fun saveCategory(scope: MenuScope, existingId: UUID?, input: CategoryInput): JsonNode {
        repo.menu(scope, lock = true)
        val id = existingId ?: UUID.randomUUID()
        val name = name(input.name, "分类名称")
        val previous = existingId?.let { repo.category(scope, it) }
        if (previous != null) {
            requireVersion(previous["version"].asLong(), input.expectedVersion)
            if (!previous["archived_at"].isNull) invalid("该分类已归档。")
        }
        val categories = repo.categories(scope, includeArchived = false)
        if (categories.any { it["id"].asText() != id.toString() && it["name"].asText().equals(name, ignoreCase = true) }) {
            conflict("CATEGORY_NAME_EXISTS", "分类名称已存在。")
        }
        val sort = input.sortOrder ?: previous?.get("sort_order")?.asInt() ?:
            ((categories.maxOfOrNull { it["sort_order"].asInt() } ?: -10) + 10).coerceAtMost(1_000_000)
        if (sort !in 0..1_000_000) invalid("排序值须在 0 到 1000000 之间。")
        val args = scope.parameters + mapOf("id" to id, "name" to name, "sort" to sort)
        if (previous == null) {
            db.update("""INSERT INTO menu_category (id,merchant_id,store_id,menu_id,name,sort_order)
                VALUES (:id,:merchant,:store,:menu,:name,:sort)""", args)
        } else {
            db.update("""UPDATE menu_category SET name=:name,sort_order=:sort,version=version+1,updated_at=now()
                WHERE ${MenuRepository.menuFilter} AND id=:id""", args)
        }
        repo.revision(scope, saved = repo.menu(scope)["state"].asText() == "saved")
        return repo.category(scope, id)
    }

    @Transactional
    fun archiveCategory(scope: MenuScope, id: UUID, input: ArchiveInput): JsonNode {
        val menu = repo.menu(scope, lock = true)
        val previous = repo.category(scope, id)
        requireVersion(previous["version"].asLong(), input.expectedVersion)
        if (!previous["archived_at"].isNull) return previous
        db.update("""UPDATE menu_category SET archived_at=now(),updated_at=now(),version=version+1
            WHERE ${MenuRepository.menuFilter} AND id=:id""", scope.parameters + ("id" to id))
        repo.revision(scope, saved = menu["state"].asText() == "saved")
        return repo.category(scope, id)
    }

    @Transactional
    fun addProductsToCategory(scope: MenuScope, categoryId: UUID, input: CategoryProductsInput): Map<String, Int> {
        if (input.productIds.isEmpty() || input.productIds.size > 500) invalid("请选择 1 至 500 道菜品或套餐。")
        val ids = input.productIds.distinct()
        val menu = repo.menu(scope, lock = true)
        if (!repo.category(scope, categoryId).path("archived_at").isNull) invalid("请选择未归档分类。")
        val args = scope.parameters + mapOf("ids" to ids, "category" to categoryId)
        val eligible = db.queryForObject("""
            SELECT count(*) FROM product WHERE ${MenuRepository.menuFilter} AND id IN (:ids) AND state <> 'archived'
        """.trimIndent(), args, Int::class.java)
        if (eligible != ids.size) invalid("部分商品不在当前菜单中，或已归档，请刷新列表。")
        val added = db.update("""
            WITH added AS (
                INSERT INTO product_category_link (merchant_id,store_id,menu_id,product_id,category_id)
                SELECT merchant_id,store_id,menu_id,id,:category FROM product
                WHERE ${MenuRepository.menuFilter} AND id IN (:ids) AND category_id IS DISTINCT FROM :category
                ON CONFLICT (product_id,category_id) DO NOTHING
                RETURNING product_id
            )
            UPDATE product SET updated_at=now(),version=version+1
            WHERE id IN (SELECT product_id FROM added)
        """.trimIndent(), args)
        if (added > 0) repo.revision(scope, saved = menu.path("state").asText() == "saved")
        return mapOf("added" to added, "alreadyAssigned" to ids.size - added)
    }

    @Transactional
    fun saveProduct(scope: MenuScope, existingId: UUID?, input: ProductInput, origin: RecognizedOrigin? = null,
        beforeRevision: ((UUID) -> Unit)? = null,
    ): Map<String, Any?> {
        repo.menu(scope, lock = true)
        val id = existingId ?: UUID.randomUUID()
        val previous = existingId?.let { repo.product(scope, it) }
        if (previous != null) {
            requireVersion(previous["version"].asLong(), input.expectedVersion)
            if (previous["state"].asText() == "archived") invalid("该菜品已归档。")
        }

        val title = name(input.name, "菜品名称")
        val description = input.description?.trim()?.takeIf { it.isNotEmpty() }
        val details = input.details?.let(::productDetails) ?: ProductDetailsInput(
            previous?.path("ingredients")?.textValue(), previous?.path("portion_description")?.textValue())
        if (description != null && description.length > 2000) invalid("菜品描述最多 2000 个字符。")
        val submittedCategories = input.categoryIds?.distinct()
        if (submittedCategories != null && submittedCategories.size > 100) invalid("每个商品最多添加到 100 个分类。")
        submittedCategories?.forEach {
            if (!repo.category(scope, it).path("archived_at").isNull) invalid("请选择有效分类。")
        }
        val primaryCategory = if (submittedCategories == null) input.categoryId else submittedCategories.firstOrNull()
        primaryCategory?.let {
            val category = repo.category(scope, it)
            if (!category["archived_at"].isNull && previous?.get("category_id")?.asText() != it.toString()) {
                invalid("请选择有效分类。")
            }
        }
        if (input.mode !in setOf("fixed", "variant", "measured")) invalid("请选择固定价、多规格或称重计量。")
        if (input.skus.size > 60) invalid("每道菜最多 60 个规格。")
        if (input.mode != "variant" && input.skus.isNotEmpty() ||
            input.mode == "variant" && (input.amountMinor != null || input.billingUnit != null) ||
            input.mode != "measured" && input.measured != null) {
            invalid("价格和规格须符合选择的销售方式。")
        }
        CentralPriceRules.validate(input.amountMinor)
        val unit = unit(input.billingUnit)
        val measurement = input.measured?.let {
            validateQuantity(it.quantity, "每份数量")
            CentralPriceRules.validate(it.priceMinor)
            it.copy(quantityUnit = unit(it.quantityUnit), salesUnit = unit(it.salesUnit))
        }
        val measuredReady = measurement != null && measurement.quantity != null && measurement.quantityUnit != null &&
            measurement.salesUnit != null && measurement.priceMinor != null && CentralPriceRules.known(input.amountMinor, unit)
        if (measurement?.confirmed == true && !measuredReady) invalid("确认前请填写原始价格与单位、每份数量和单位、线上售卖单位及售价。")
        val variants = input.skus.map { sku ->
            CentralPriceRules.validate(sku.amountMinor)
            val cleaned = sku.name?.trim()?.takeIf { it.isNotEmpty() }?.let { name(it, "规格名称") }
            sku.copy(name = cleaned, billingUnit = unit(sku.billingUnit))
        }
        val ids = variants.mapNotNull { it.id }
        if (ids.toSet().size != ids.size) invalid("规格不能重复提交。")
        val activeNames = variants.filter { it.active }.mapNotNull { it.name?.lowercase() }
        if (activeNames.toSet().size != activeNames.size) invalid("启用规格名称不能重复。")
        val current = if (previous != null) repo.detail(scope, id) else emptyMap()
        val oldSkus = jsonRows(current, "skus").associateBy { UUID.fromString(it["id"].asText()) }
        val oldPrices = jsonRows(current, "reference_prices")
        if (input.structure == null && current["sales_draft"] != null && !input.saveAsDraft) {
            invalid("请先补充草稿中的套餐或自选规则。")
        }
        if (ids.any { !oldSkus.containsKey(it) }) missing()
        if (input.currentOnly && variants.any { it.id != null && it.name == null }) invalid("请填写规格名称。")
        if (!input.currentOnly && variants.any { it.id != null && !complete(it) }) invalid("已确认规格须保留规格名、单位和价格。")
        if (input.currentOnly) {
            val retained = variants.filter { it.active }.mapNotNull { it.id }.toSet()
            val removed = oldSkus.filterValues { it.path("active").asBoolean() }.keys - retained
            if (removed.isNotEmpty() && db.queryForObject("""
                SELECT EXISTS (SELECT FROM combo_item WHERE ${MenuRepository.menuFilter} AND component_sku_id IN (:ids))
            """.trimIndent(), scope.parameters + ("ids" to removed), Boolean::class.java) == true) {
                conflict("SKU_USED_IN_COMBO", "规格仍被套餐引用，请先调整套餐。")
            }
        }
        val draftSkus = variants.filter { it.id == null &&
            (if (input.currentOnly) it.name == null else input.saveAsDraft || !complete(it)) }
        val ready = when (input.mode) {
            "fixed" -> CentralPriceRules.known(input.amountMinor, unit)
            "measured" -> measuredReady && measurement?.confirmed == true
            else -> variants.any { it.active } && variants.filter { it.active }.all(::complete) && draftSkus.none { it.active }
        }
        val state = when {
            input.saveAsDraft -> "draft"
            ready -> "active"
            else -> "incomplete"
        }
        val args = scope.parameters + mapOf("id" to id, "name" to title, "description" to description,
            "ingredients" to details.ingredients, "portionDescription" to details.portion,
            "category" to primaryCategory, "state" to state)
        if (previous == null) {
            db.update("""INSERT INTO product (id,merchant_id,store_id,menu_id,category_id,name,description,ingredients,
                portion_description,state,recognition_task_id,source_region_id)
                VALUES (:id,:merchant,:store,:menu,:category,:name,:description,:ingredients,:portionDescription,:state,:originTask,:originRegion)""",
                args + mapOf("originTask" to origin?.taskId, "originRegion" to origin?.regionId))
        } else {
            db.update("""UPDATE product SET name=:name,description=:description,ingredients=:ingredients,
                portion_description=:portionDescription,category_id=:category,
                state=:state,updated_at=now(),version=version+1 WHERE ${MenuRepository.menuFilter} AND id=:id""", args)
        }
        if (submittedCategories != null) {
            db.update("DELETE FROM product_category_link WHERE ${MenuRepository.menuFilter} AND product_id=:id", args)
            submittedCategories.drop(1).forEach { category ->
                db.update("""INSERT INTO product_category_link (merchant_id,store_id,menu_id,product_id,category_id)
                    VALUES (:merchant,:store,:menu,:id,:link)""", args + ("link" to category))
            }
        }
        val oldRules = jsonRows(current, "sale_rules")
        saveMode(scope, id, input.mode, oldRules)
        if (input.mode != "variant") {
            val status = when {
                input.amountMinor == null -> "missing"
                input.mode == "measured" && !input.saveAsDraft && unit != null -> "confirmed"
                state != "active" -> "pending"
                else -> "confirmed"
            }
            val oldSource = oldRules.firstOrNull { it["kind"].asText() == "measured" && it["sku_id"].isNull }
                ?.path("source_price_id")?.takeUnless(JsonNode::isNull)?.asText()
            val previousPrice = oldPrices.firstOrNull { it["sku_id"].isNull && it["billing_unit"].asText(null) == unit }
                ?: oldPrices.firstOrNull { it["sku_id"].isNull && it["id"].asText() == oldSource }
                ?: oldPrices.firstOrNull { it["sku_id"].isNull }
            val priceId = savePrice(scope, id, null, input.amountMinor, unit, status, previousPrice)
            if (input.mode == "measured") saveMeasured(scope, id, priceId, measurement, state == "active")
        }
        saveVariants(scope, id, variants - draftSkus.toSet(), oldSkus, oldPrices)
        if (input.mode == "fixed") {
            db.update("""
                INSERT INTO product_sku (id,merchant_id,store_id,product_id,name,billing_unit,implicit_default)
                VALUES (:id,:merchant,:store,:id,'默认规格',:unit,true)
                ON CONFLICT (product_id) WHERE implicit_default DO UPDATE SET
                    billing_unit=EXCLUDED.billing_unit,active=true,updated_at=now(),version=product_sku.version+1
                WHERE product_sku.billing_unit IS DISTINCT FROM EXCLUDED.billing_unit OR NOT product_sku.active
            """.trimIndent(), args + ("unit" to unit))
        } else {
            db.update("UPDATE product_sku SET active=false WHERE product_id=:id AND implicit_default AND active", args)
        }
        origin?.portion?.let { portion ->
            db.update("""
                INSERT INTO sale_rule (id,merchant_id,store_id,product_id,kind,portion_quantity,portion_unit,
                    portion_price_minor,confirmed_by,confirmed_at)
                VALUES (:rule,:merchant,:store,:id,'measured',:quantity,:unit,:amount,:actor,now())
            """.trimIndent(), args + mapOf("rule" to UUID.randomUUID(), "quantity" to portion.quantity, "unit" to portion.unit,
                "amount" to input.amountMinor))
        }
        val editorDrafts = repo.editorDrafts(scope)
        if (draftSkus.isEmpty()) editorDrafts.remove(id.toString())
        else editorDrafts.set<JsonNode>(id.toString(), json.valueToTree(draftSkus))
        input.structure?.let {
            val key = "sales:$id"
            if (sales.save(scope, id, it, current, input.saveAsDraft, input.currentOnly)) editorDrafts.remove(key)
            else editorDrafts.set<JsonNode>(key, json.valueToTree(it))
        }
        beforeRevision?.invoke(id)
        if (input.currentOnly) repo.updateEditor(scope, editorDrafts)
        else repo.revision(scope, saved = state == "active", editorDrafts = editorDrafts)
        return repo.detail(scope, id)
    }

    @Transactional
    fun archiveProduct(scope: MenuScope, id: UUID, input: ArchiveInput): Map<String, Any?> {
        val menu = repo.menu(scope, lock = true)
        val previous = repo.product(scope, id)
        requireVersion(previous["version"].asLong(), input.expectedVersion)
        if (previous["state"].asText() == "archived") return repo.detail(scope, id)
        val referencing = repo.rows("""
            SELECT to_jsonb(p.name) FROM product p WHERE p.state<>'archived' AND p.menu_id=:menu
              AND EXISTS (SELECT 1 FROM combo_item i WHERE i.combo_product_id=p.id AND i.component_product_id=:id)
            ORDER BY p.name,p.id
        """.trimIndent(), scope.parameters + ("id" to id)).map { it.asText() }
        if (referencing.isNotEmpty()) conflict("PRODUCT_USED_IN_COMBO",
            "该商品被 ${referencing.size} 个套餐引用：${referencing.joinToString("、")}。请先调整套餐。")
        val onSale = repo.platformLinks(scope, id).any { it["observed_state"].asText() == "on_sale" }
        if (onSale && !input.acknowledgeOnSale) {
            conflict("PLATFORM_STILL_ON_SALE", "关联的美团商品仍在售。归档只影响中央菜单，请确认。")
        }
        db.update("""UPDATE product SET state='archived',archived_at=now(),updated_at=now(),version=version+1
            WHERE ${MenuRepository.menuFilter} AND id=:id""", scope.parameters + ("id" to id))
        repo.revision(scope, saved = menu["state"].asText() == "saved")
        return repo.detail(scope, id)
    }

    private fun saveMode(scope: MenuScope, product: UUID, mode: String, rules: List<JsonNode>) {
        val previous = rules.firstOrNull { it["sku_id"].isNull && it["kind"].asText() in setOf("fixed", "variant") }
        val args = scope.parameters + mapOf("product" to product, "kind" to mode)
        if (mode == "measured") {
            db.update("""DELETE FROM sale_rule WHERE ${MenuRepository.scopeFilter} AND product_id=:product
                AND sku_id IS NULL AND kind IN ('fixed','variant')""", args)
            return
        }
        db.update("""DELETE FROM sale_rule WHERE ${MenuRepository.scopeFilter} AND product_id=:product
            AND sku_id IS NULL AND kind='measured'""", args)
        if (previous == null) {
            db.update("""INSERT INTO sale_rule (id,merchant_id,store_id,product_id,kind)
                VALUES (:id,:merchant,:store,:product,:kind)""", args + ("id" to UUID.randomUUID()))
        } else if (previous["kind"].asText() != mode) {
            db.update("""UPDATE sale_rule SET kind=:kind,version=version+1,updated_at=now()
                WHERE ${MenuRepository.scopeFilter} AND product_id=:product AND id=:id""",
                args + ("id" to UUID.fromString(previous["id"].asText())))
        }
    }

    private fun saveMeasured(scope: MenuScope, product: UUID, source: UUID, input: MeasuredInput?, confirmed: Boolean) {
        db.update("""
            INSERT INTO sale_rule (id,merchant_id,store_id,product_id,kind,source_price_id,portion_quantity,
                portion_unit,portion_sales_unit,portion_price_minor,confirmed_by,confirmed_at)
            VALUES (:id,:merchant,:store,:product,'measured',:source,:quantity,:unit,:salesUnit,:price,
                CASE WHEN :confirmed THEN :actor END,CASE WHEN :confirmed THEN now() END)
            ON CONFLICT (product_id,sku_id,kind) DO UPDATE SET source_price_id=EXCLUDED.source_price_id,
                portion_quantity=EXCLUDED.portion_quantity,portion_unit=EXCLUDED.portion_unit,
                portion_sales_unit=EXCLUDED.portion_sales_unit,portion_price_minor=EXCLUDED.portion_price_minor,
                confirmed_by=EXCLUDED.confirmed_by,confirmed_at=EXCLUDED.confirmed_at,version=sale_rule.version+1,updated_at=now()
        """.trimIndent(), scope.parameters + mapOf("id" to UUID.randomUUID(), "product" to product, "source" to source,
            "quantity" to input?.quantity, "unit" to input?.quantityUnit, "salesUnit" to input?.salesUnit,
            "price" to input?.priceMinor, "confirmed" to confirmed))
    }

    private fun saveVariants(
        scope: MenuScope, product: UUID, variants: List<SkuInput>,
        oldSkus: Map<UUID, JsonNode>, oldPrices: List<JsonNode>,
    ) {
        val args = scope.parameters + ("product" to product)
        // Temporarily release active-name keys so exchanging two names is atomic.
        db.update("""UPDATE product_sku SET active=false WHERE ${MenuRepository.scopeFilter} AND product_id=:product AND active AND NOT implicit_default""", args)
        val submitted = variants.mapNotNull { it.id }.toSet()
        oldSkus.filter { (id, sku) -> id !in submitted && sku["active"].asBoolean() }.keys.forEach { id ->
            db.update("""UPDATE product_sku SET version=version+1,updated_at=now()
                WHERE ${MenuRepository.scopeFilter} AND product_id=:product AND id=:id""", args + ("id" to id))
        }
        variants.forEach { sku ->
            val id = sku.id ?: UUID.randomUUID()
            val skuArgs = args + mapOf("id" to id, "name" to sku.name, "unit" to sku.billingUnit, "active" to sku.active)
            val previous = oldSkus[id]
            if (previous == null) {
                db.update("""INSERT INTO product_sku (id,merchant_id,store_id,product_id,name,billing_unit,active,confirmed_by,confirmed_at)
                    VALUES (:id,:merchant,:store,:product,:name,:unit,:active,:actor,now())""", skuArgs)
            } else {
                val changed = previous["name"].asText() != sku.name || previous["billing_unit"].asText() != sku.billingUnit ||
                    previous["active"].asBoolean() != sku.active
                db.update("""UPDATE product_sku SET name=:name,billing_unit=:unit,active=:active,
                    version=version+CASE WHEN :changed THEN 1 ELSE 0 END,
                    updated_at=CASE WHEN :changed THEN now() ELSE updated_at END,
                    confirmed_by=CASE WHEN :changed THEN :actor ELSE confirmed_by END,
                    confirmed_at=CASE WHEN :changed THEN now() ELSE confirmed_at END
                    WHERE ${MenuRepository.scopeFilter} AND product_id=:product AND id=:id""", skuArgs + ("changed" to changed))
            }
            val previousPrice = oldPrices.firstOrNull {
                it["sku_id"].asText() == id.toString() && it["billing_unit"].asText() == sku.billingUnit
            } ?: oldPrices.firstOrNull { it["sku_id"].asText() == id.toString() }
            val status = when {
                sku.amountMinor == null -> "missing"
                sku.billingUnit == null -> "pending"
                else -> "confirmed"
            }
            savePrice(scope, product, id, sku.amountMinor, sku.billingUnit, status, previousPrice)
        }
    }

    private fun savePrice(
        scope: MenuScope, product: UUID, sku: UUID?, amount: Long?, unit: String?, status: String, previous: JsonNode?,
    ): UUID {
        val id = previous?.get("id")?.asText()?.let(UUID::fromString) ?: UUID.randomUUID()
        if (previous != null && previous["amount_minor"].takeUnless { it.isNull }?.asLong() == amount &&
            previous["billing_unit"].takeUnless { it.isNull }?.asText() == unit && previous["status"].asText() == status) return id
        val args = scope.parameters + mapOf("id" to id, "product" to product, "sku" to sku, "amount" to amount,
            "unit" to unit, "status" to status, "actor" to scope.actorId.takeIf { status == "confirmed" })
        if (previous == null) {
            db.update("""INSERT INTO reference_price (id,merchant_id,store_id,product_id,sku_id,amount_minor,billing_unit,status,confirmed_by,confirmed_at)
                VALUES (:id,:merchant,:store,:product,:sku,:amount,:unit,:status,:actor,
                    CASE WHEN :status='confirmed' THEN now() END)""", args)
        } else {
            db.update("""UPDATE reference_price SET amount_minor=:amount,billing_unit=:unit,status=:status,candidate_id=NULL,
                confirmed_by=:actor,confirmed_at=CASE WHEN :status='confirmed' THEN now() END,version=version+1,updated_at=now()
                WHERE ${MenuRepository.scopeFilter} AND product_id=:product AND id=:id""", args)
        }
        val after = repo.rows("""
            SELECT to_jsonb(p) FROM reference_price p WHERE ${MenuRepository.scopeFilter} AND product_id=:product AND id=:id
        """.trimIndent(), args).single()
        db.update("""
            INSERT INTO correction_record (id,merchant_id,store_id,product_id,candidate_id,actor_id,field_path,before_value,after_value)
            VALUES (:event,:merchant,:store,:product,:candidate,:changedBy,:field,CAST(:before AS jsonb),CAST(:after AS jsonb))
        """.trimIndent(), args + mapOf("event" to UUID.randomUUID(), "field" to "reference_prices.$id",
            "changedBy" to scope.actorId, "before" to previous?.toString(), "after" to after.toString(),
            "candidate" to previous?.get("candidate_id")?.takeUnless(JsonNode::isNull)?.asText()?.let(UUID::fromString)))
        return id
    }

    private fun complete(sku: SkuInput) = sku.name != null && CentralPriceRules.known(sku.amountMinor, sku.billingUnit)

    private fun name(value: String, field: String) = value.trim().also {
        if (it.isEmpty() || it.length > 120) invalid("${field}须为 1 到 120 个字符。")
    }

    private fun unit(value: String?) = value?.trim()?.takeIf { it.isNotEmpty() }?.also {
        if (it.length > 24) invalid("计价单位最多 24 个字符。")
    }

    @Suppress("UNCHECKED_CAST")
    private fun jsonRows(detail: Map<String, Any?>, key: String) = detail[key] as? List<JsonNode> ?: emptyList()
}
