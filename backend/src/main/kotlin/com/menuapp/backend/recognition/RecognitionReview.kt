package com.menuapp.backend.recognition

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.databind.node.ObjectNode
import com.menuapp.backend.menu.*
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.context.annotation.Profile
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.math.BigDecimal
import java.text.Normalizer
import java.util.Locale
import java.util.UUID

data class ReviewSku(val name: String, val unit: String, val amount: Long?, val candidateId: UUID? = null,
    val confirmed: Boolean = false)
data class ReviewPortion(val content: String, val quantity: BigDecimal?, val unit: String)
data class ReviewEdit(
    val name: String, val categoryId: UUID? = null, val mode: String = "fixed",
    val unit: String? = null, val amount: Long? = null, val candidateId: UUID? = null,
    val skus: List<ReviewSku> = emptyList(), val draftOnly: Boolean = false, val portion: ReviewPortion? = null,
    val salesUnit: String? = null, val combo: List<ReviewComboItem> = emptyList(),
    val optionGroups: List<ReviewOptionGroup> = emptyList(),
    val details: ProductDetailsInput? = null, val description: String? = null,
)
data class ReviewAction(val version: Long, val action: String, val edit: ReviewEdit? = null)
data class ManualReviewDraft(val id: UUID, val pageNumber: Int)
data class ReviewSelection(val id: UUID, val version: Long)
data class ReviewBatch(val items: List<ReviewSelection>, val keepDuplicates: Boolean = false,
    val confirmAndSave: Boolean = false, val menuName: String? = null)
data class ReviewAddOn(val version: Long, val targetId: UUID, val targetKind: String, val name: String, val extraMinor: Long?)

@Service
@Profile("local-menu & !prod & !production")
@ConditionalOnProperty(name = ["menu.recognition.enabled", "menu.import.enabled", "menu.database.enabled"], havingValue = "true")
internal class RecognitionReview(private val tasks: RecognitionTasks, private val repo: MenuRepository,
    private val central: MenuService, private val json: ObjectMapper) {
    private val db get() = repo.db
    private val relations = ReviewRelations(repo)

    fun list(identity: MenuScope, task: UUID): Map<String, Any> {
        val status = tasks.task(identity, task)
        val entry = status.getValue("task") as JsonNode
        val scope = identity.copy(menuId = entry.optionalUid("target_menu_id"))
        val args = scope.parameters + ("task" to task)
        val items = repo.rows("""
            SELECT to_jsonb(i) || jsonb_build_object('page_no',p.page_no,'import_resource_id',p.import_resource_id,
              'candidates',COALESCE((SELECT jsonb_agg(to_jsonb(c) || jsonb_build_object(
                    'polygon',r.polygon,'ocr_text',r.raw_text) ORDER BY r.reading_order,c.amount_minor,c.id)
                FROM recognition_price_candidate c JOIN recognition_region r ON r.id=c.price_region_id
                WHERE c.merchant_id=:merchant AND c.store_id=:store AND c.review_item_id=i.id),'[]'),
              'source_spans',COALESCE((SELECT jsonb_agg(to_jsonb(r) ORDER BY r.reading_order)
                FROM recognition_region r WHERE r.page_id=i.page_id AND i.source_regions @> jsonb_build_array(r.id::text)),'[]'),
              'reviewed',EXISTS (SELECT 1 FROM recognition_review_audit a WHERE a.item_id=i.id AND a.action='save'),
              'review_touched',EXISTS (SELECT 1 FROM recognition_review_audit a WHERE a.item_id=i.id))
            FROM recognition_review_item i JOIN recognition_page p ON p.id=i.page_id
            LEFT JOIN recognition_region sr ON sr.id=i.source_region_id
            WHERE i.merchant_id=:merchant AND i.store_id=:store AND i.task_id=:task
            ORDER BY p.page_no,sr.reading_order NULLS LAST,i.created_at,i.id
        """.trimIndent(), args)
        val unassigned = repo.rows("""
            SELECT jsonb_build_object('id',r.id,'page_no',p.page_no,'raw_text',r.raw_text,'polygon',r.polygon)
            FROM recognition_page p JOIN recognition_region r ON r.page_id=p.id
            WHERE p.merchant_id=:merchant AND p.store_id=:store AND p.task_id=:task AND (
                EXISTS (SELECT 1 FROM recognition_semantic_attempt a
                    WHERE a.page_id=p.id AND a.status='succeeded'
                      AND a.summary->'unassigned_region_ids' @> jsonb_build_array(r.id::text))
                OR (p.status='succeeded' AND EXISTS (
                    SELECT 1 FROM recognition_ocr_attempt a
                    WHERE a.page_id=p.id AND a.error_code IS NULL
                      AND jsonb_typeof(a.layout->'originalRegionCount')='number'
                      AND a.layout->'originalRegionCount' >= to_jsonb(r.reading_order)
                ) AND NOT EXISTS (
                    SELECT 1 FROM recognition_review_item i WHERE i.page_id=p.id AND (
                        i.source_regions @> jsonb_build_array(r.id::text) OR EXISTS (
                            SELECT 1 FROM recognition_price_candidate c WHERE c.review_item_id=i.id AND c.price_region_id=r.id
                        )
                    )
                ))
            )
            ORDER BY p.page_no,r.reading_order
        """.trimIndent(), args)
        return status + mapOf("items" to items.map { row ->
            val state = row.path("state").asText()
            if (state !in setOf("draft", "confirmed")) return@map row
            val data = suggestedEdit(scope, row)
            row.deepCopy<ObjectNode>().apply {
                set<JsonNode>("edit", json.valueToTree(data))
                put("bulk_ready", row.path("sales_hint").asText() != "add_on" &&
                    (state == "confirmed" || canBulkConfirm(row, data)))
            }
        }, "categories" to if (scope.menuId == null) emptyList() else repo.categories(scope, false),
            "component_products" to if (scope.menuId == null) emptyList() else central.components(scope),
            "attachment_products" to if (scope.menuId == null) emptyList() else relations.attachmentProducts(scope),
            "unassigned_spans" to unassigned)
    }

    @Transactional
    fun addManual(identity: MenuScope, task: UUID, input: ManualReviewDraft): Map<String, Any> {
        val scope = identity.copy(menuId = requireOpen(identity, task).optionalUid("target_menu_id"))
        val args = scope.parameters + mapOf("task" to task, "id" to input.id, "number" to input.pageNumber,
            "edit" to json.writeValueAsString(ReviewEdit("")))
        val existing = repo.rows("""
            SELECT to_jsonb(i) || jsonb_build_object('page_no',p.page_no) FROM recognition_review_item i
            JOIN recognition_page p ON p.id=i.page_id
            WHERE i.merchant_id=:merchant AND i.store_id=:store AND i.task_id=:task AND i.id=:id
        """.trimIndent(), args).singleOrNull()
        if (existing != null) {
            if (!existing.path("source_region_id").isNull || existing.path("page_no").asInt() != input.pageNumber) {
                conflict("REVIEW_MANUAL_ID_CONFLICT", "该补录编号已用于另一条目。")
            }
            return list(scope, task)
        }
        val inserted = db.update("""
            INSERT INTO recognition_review_item (id,merchant_id,store_id,task_id,page_id,source_regions,
                raw_name,normalized_name,sales_hint,reasons,edit)
            SELECT :id,:merchant,:store,:task,p.id,'[]','','','fixed','["MANUAL_ENTRY"]',CAST(:edit AS jsonb)
            FROM recognition_page p WHERE p.task_id=:task AND p.merchant_id=:merchant AND p.store_id=:store
                AND p.page_no=:number AND p.status='succeeded' ON CONFLICT (id) DO NOTHING
        """.trimIndent(), args)
        if (inserted != 1) invalid("请在识别成功的页面上补录菜品。")
        return list(scope, task)
    }

    @Transactional
    fun change(identity: MenuScope, task: UUID, id: UUID, input: ReviewAction): Map<String, Any> {
        val scope = identity.copy(menuId = requireOpen(identity, task).optionalUid("target_menu_id"))
        val row = item(scope, task, id)
        requireVersion(row.path("version").asLong(), input.version)
        if (row.path("state").asText() in setOf("saved", "deleted")) invalid("该条目已归档或进入中央菜单。")
        val next = when (input.action) {
            "save" -> "draft"
            "confirm" -> "confirmed"
            "defer" -> "deferred"
            "unreadable" -> "unreadable"
            "delete" -> "deleted"
            else -> invalid("不支持的校对操作。")
        }
        val previous = if (input.edit == null) suggestedEdit(scope, withReviewContext(scope, row)) else reviewEdit(scope, row)
        val edit = input.edit?.let { carryUnchangedSources(previous, it) } ?: previous
        val sources = edit.optionGroups.flatMap { it.options }.mapNotNull { it.sourceItemId }
        if (sources.distinct().size != sources.size || !linkedAddOns(row).containsAll(sources)) {
            invalid("自选项的加料来源无效，请刷新校对结果。")
        }
        validate(scope, row, edit, next == "confirmed")
        val detach = if (next in setOf("deferred", "unreadable", "deleted")) {
            detachAddOns(scope, task, row, previous, edit)
        } else emptySet()
        write(scope, task, row, next, edit.copy(optionGroups = relations.withoutAddOns(edit.optionGroups, detach)), input.action,
            hints = row.path("relation_hints").filterNot { hint -> detach.any { linkedSource(hint) == it } })
        return list(scope, task)
    }

    @Transactional
    fun attachAddOn(identity: MenuScope, task: UUID, id: UUID, input: ReviewAddOn): Map<String, Any> {
        val scope = identity.copy(menuId = requireOpen(identity, task).optionalUid("target_menu_id"))
        val source = item(scope, task, id)
        requireVersion(source.path("version").asLong(), input.version)
        if (source.path("sales_hint").asText() != "add_on" || source.path("state").asText() in setOf("saved", "deleted")) {
            invalid("请选择尚未关联的加料候选。")
        }
        val name = input.name.trim()
        if (name.isEmpty() || name.length > 120) invalid("请填写有效的加料名称。")
        CentralPriceRules.validate(input.extraMinor)
        val prices = repo.rows("""
            SELECT jsonb_build_object('id',price_region_id,'text',raw_text) FROM recognition_price_candidate
            WHERE merchant_id=:merchant AND store_id=:store AND review_item_id=:id ORDER BY price_region_id,raw_text
        """.trimIndent(), scope.parameters + ("id" to id))
        val evidence = (source.path("source_regions").map(JsonNode::asText) + prices.map { it.path("id").asText() }).distinct()
        val label = (listOf(source.path("raw_name").asText()) + prices.map { it.path("text").asText() }).distinct().joinToString(" · ")
        val option = ReviewOption(name, input.extraMinor)
        val pending = input.targetKind == "central" && input.extraMinor == null
        val target = when (input.targetKind) {
            "review" -> {
                val host = item(scope, task, input.targetId)
                val edit = reviewEdit(scope, host)
                if (host.path("sales_hint").asText() == "add_on" || host.path("state").asText() !in setOf("draft", "confirmed") ||
                    edit.name.isBlank()) invalid("请选择同一任务中可编辑的主菜。")
                val next = edit.copy(optionGroups = relations.withAddOn(edit.optionGroups, option.copy(sourceItemId = id)))
                validate(scope, host, next, false)
                write(scope, task, host, "draft", next, "attach_add_on", relation = json.valueToTree(mapOf(
                    "kind" to "add_on", "rawText" to label, "evidenceIds" to evidence,
                    "details" to mapOf("sourceItemId" to id, "extraMinor" to input.extraMinor),
                )))
                edit.name
            }
            "central" -> {
                repo.menu(scope, lock = true)
                val host = repo.product(scope, input.targetId)
                if (host.path("state").asText() != "active") invalid("请选择已启用的中央主菜。")
                if (!pending) relations.addToProduct(scope, input.targetId, name, requireNotNull(input.extraMinor))
                host.path("name").asText()
            }
            else -> invalid("请选择有效的主菜来源。")
        }
        write(scope, task, source, if (pending) "draft" else "saved", edit(source).copy(name = name, amount = input.extraMinor),
            if (pending) "add_on_pending" else "attach_add_on", relation = json.valueToTree(mapOf(
                "kind" to "add_on_target", "rawText" to label, "evidenceIds" to evidence,
                "details" to mapOf("targetId" to input.targetId, "targetKind" to input.targetKind, "targetName" to target,
                    "extraMinor" to input.extraMinor, "pending" to pending),
            )))
        return list(scope, task)
    }

    private fun detachAddOns(scope: MenuScope, task: UUID, host: JsonNode, previous: ReviewEdit, proposed: ReviewEdit): Set<UUID> {
        val options = (previous.optionGroups + proposed.optionGroups).flatMap { it.options }.associateBy { it.sourceItemId }
        val hostId = host.path("id").asText()
        return linkedAddOns(host).filterTo(mutableSetOf()) { id ->
            val source = findItem(scope, task, id) ?: return@filterTo false
            if (source.path("sales_hint").asText() != "add_on" || source.path("state").asText() != "saved" ||
                !source.path("product_id").isNull) return@filterTo false
            val hints = source.path("relation_hints").toList()
            val link = hints.singleOrNull { hint ->
                val target = hint.path("details")
                hint.path("kind").asText() == "add_on_target" && target.path("targetKind").asText() == "review" &&
                    target.path("targetId").asText() == hostId
            } ?: return@filterTo false
            val sourceEdit = edit(source)
            val updated = options[id]?.let { sourceEdit.copy(name = it.name, amount = it.extraMinor) } ?: sourceEdit
            write(scope, task, source, "draft", updated, "detach_add_on", hints = hints.filterNot { it == link })
            true
        }
    }

    private fun linkedSource(hint: JsonNode): UUID? = hint.path("details").path("sourceItemId").textValue()
        ?.takeIf { hint.path("kind").asText() == "add_on" }?.let(UUID::fromString)

    private fun linkedAddOns(row: JsonNode) = row.path("relation_hints").mapNotNull(::linkedSource).toSet()

    private data class LegacyOption(val group: Int, val option: Int, val generatedGroup: Boolean)

    private fun reviewEdit(scope: MenuScope, row: JsonNode): ReviewEdit {
        val current = edit(row)
        val missing = linkedAddOns(row) - current.optionGroups.flatMap { it.options }.mapNotNull { it.sourceItemId }.toSet()
        if (missing.isEmpty()) return current
        val events = repo.rows("""
            SELECT to_jsonb(a) FROM recognition_review_audit a
            WHERE merchant_id=:merchant AND store_id=:store AND item_id=:id
              AND (after_value->>'version')::bigint <= :version
            ORDER BY (after_value->>'version')::bigint
        """.trimIndent(), scope.parameters + mapOf("id" to row.uid("id"), "version" to row.path("version").asLong()))
        val last = events.lastOrNull()?.path("after_value") ?: return current
        if (last.path("version") != row.path("version") || edit(last).optionGroups != current.optionGroups) return current
        val positions = mutableMapOf<UUID, LegacyOption>()
        // Only audit-proven positions survive. Older drafts did not distinguish a replaced option from a manual one.
        events.forEach { event ->
            val before = event.path("before_value")
            val after = event.path("after_value")
            val oldGroups = edit(before).optionGroups
            val newGroups = edit(after).optionGroups
            val attach = event.path("action").asText() == "attach_add_on"
            positions.entries.removeIf { (_, position) ->
                val old = oldGroups.getOrNull(position.group)
                val new = newGroups.getOrNull(position.group)
                old != new && !(attach && appended(old, new))
            }
            val source = (linkedAddOns(after) - linkedAddOns(before)).singleOrNull()
            if (attach && source != null) {
                val index = newGroups.indices.singleOrNull { appended(oldGroups.getOrNull(it), newGroups[it]) }
                if (index != null && newGroups[index].options.last().sourceItemId == null) {
                    val generated = index == oldGroups.size || positions.values.any { it.group == index && it.generatedGroup }
                    positions[source] = LegacyOption(index, newGroups[index].options.lastIndex, generated)
                }
            }
        }
        val proven = positions.filterKeys { it in missing }
        val legacy = proven.entries.associate { (id, pos) -> (pos.group to pos.option) to id }
        val generated = proven.values.filter { it.generatedGroup }.map { it.group }.toSet()
        return current.copy(optionGroups = current.optionGroups.mapIndexed { groupIndex, group ->
            group.copy(generatedForAddOns = group.generatedForAddOns || groupIndex in generated,
                options = group.options.mapIndexed { optionIndex, option ->
                    legacy[groupIndex to optionIndex]?.let { option.copy(sourceItemId = it) } ?: option
                })
        })
    }

    private fun appended(old: ReviewOptionGroup?, new: ReviewOptionGroup?): Boolean = new != null &&
        if (old == null) new.options.size == 1 else new.options.size == old.options.size + 1 && new.copy(options = new.options.dropLast(1)) == old

    private fun carryUnchangedSources(current: ReviewEdit, proposed: ReviewEdit): ReviewEdit = proposed.copy(
        details = proposed.details ?: current.details,
        description = proposed.description ?: current.description,
        optionGroups = proposed.optionGroups.mapIndexed { index, group ->
            val previous = current.optionGroups.getOrNull(index) ?: return@mapIndexed group
            val withoutSources = previous.copy(generatedForAddOns = false, options = previous.options.map { it.copy(sourceItemId = null) })
            if (group == withoutSources) previous else group
        })

    @Transactional
    fun save(identity: MenuScope, task: UUID, request: ReviewBatch): Map<String, Any> {
        val entry = requireOpen(identity, task)
        selections(request.items, if (request.confirmAndSave) 500 else 100)
        val target = entry.optionalUid("target_menu_id")
        val menu = target ?: run {
            if (!entry.path("creates_menu").asBoolean()) invalid("该历史任务没有可写入的菜单。")
            val name = request.menuName ?: entry.path("menu_name").textValue() ?: invalid("请确认新菜单名称。")
            central.createMenu(identity, name).also { tasks.bindNewMenu(identity, task, it) }
        }
        val scope = identity.copy(menuId = menu)
        repo.menu(scope, lock = true)
        val rows = request.items.map { selection ->
            val row = item(scope, task, selection.id)
            if (row.path("sales_hint").asText() == "add_on") invalid("请先将加料关联到主菜。")
            val state = row.path("state").asText()
            if (state != "saved") {
                requireVersion(row.path("version").asLong(), selection.version)
                if (state == "draft" && request.confirmAndSave) {
                    val contextual = withReviewContext(scope, row)
                    val suggested = suggestedEdit(scope, contextual)
                    val data = if (suggested.mode == "variant" && !suggested.draftOnly) {
                        suggested.copy(skus = suggested.skus.map { it.copy(confirmed = true) })
                    } else suggested
                    if (!canBulkConfirm(contextual, suggested)) invalid("部分菜品仍需单独核对，请刷新列表。")
                    validate(scope, row, data, true)
                    write(scope, task, row, "confirmed", data, "batch_confirm")
                    return@map item(scope, task, selection.id)
                }
                if (state != "confirmed") invalid("只可保存已确认菜品。")
            }
            row
        }
        val names = if (!request.keepDuplicates) repo.rows("""
            SELECT to_jsonb(name) FROM product WHERE ${MenuRepository.menuFilter} AND state<>'archived'
        """.trimIndent(), scope.parameters).map { nameKey(it.asText()) }.toMutableSet() else mutableSetOf()
        val productIds = rows.map { row ->
            if (row.path("state").asText() == "saved") return@map row.uid("product_id")
            val data = edit(row)
            validate(scope, row, data, true)
            if (!request.keepDuplicates && !names.add(nameKey(data.name))) {
                conflict("RECOGNITION_DUPLICATE", "发现同名菜品，请改名、暂缓或明确选择保留为新菜品。")
            }
            val portion = data.portion?.takeIf { row.path("sales_hint").asText() == "measured" && !data.draftOnly }
            val description = data.description?.takeIf(String::isNotBlank)
                ?: portion?.let { "商家确认每份内容：${it.content}；份量：${it.quantity} ${it.unit}" }
            val details = if (portion == null) data.details else ProductDetailsInput(data.details?.ingredients,
                "${portion.quantity} ${portion.unit}")
            val input = ProductInput(data.name, data.categoryId, description, data.mode, data.unit, data.amount,
                data.skus.map { SkuInput(name = it.name, billingUnit = it.unit, amountMinor = it.amount) }, data.draftOnly,
                details = details, currentOnly = !data.draftOnly && data.skus.any { it.amount == null })
            val origin = RecognizedOrigin(task, row.path("source_region_id").takeUnless(JsonNode::isNull)?.asText()?.let(UUID::fromString), portion?.let {
                ConfirmedPortion(requireNotNull(it.quantity), it.unit)
            })
            val product = central.saveProduct(scope, null, input, origin) { newProduct ->
                if (!data.draftOnly) relations.save(scope, newProduct, data)
            }["product"] as JsonNode
            val id = product.uid("id")
            db.update("""
                UPDATE recognition_price_candidate SET product_id=:product
                WHERE merchant_id=:merchant AND store_id=:store AND review_item_id=:id
            """.trimIndent(), scope.parameters + mapOf("id" to row.uid("id"), "product" to id))
            write(scope, task, row, "saved", data, "save_central", id)
            id
        }
        return mapOf("menuId" to menu, "productIds" to productIds)
    }

    @Transactional
    fun confirm(identity: MenuScope, task: UUID, request: ReviewBatch): Map<String, Any> {
        val scope = identity.copy(menuId = requireOpen(identity, task).optionalUid("target_menu_id"))
        selections(request.items)
        request.items.forEach { selection ->
            val row = item(scope, task, selection.id)
            requireVersion(row.path("version").asLong(), selection.version)
            val reviewed = db.queryForObject("""
                SELECT EXISTS (SELECT 1 FROM recognition_review_audit
                    WHERE merchant_id=:merchant AND store_id=:store AND item_id=:id AND action='save')
            """.trimIndent(), scope.parameters + ("id" to selection.id), Boolean::class.java)
            if (row.path("state").asText() != "draft" || reviewed != true) invalid("批量确认仅接受已保存校对草稿的条目。")
            val data = edit(row)
            validate(scope, row, data, true)
            write(scope, task, row, "confirmed", data, "batch_confirm")
        }
        return list(scope, task)
    }

    private fun selections(items: List<ReviewSelection>, limit: Int = 100) {
        if (items.isEmpty() || items.size > limit || items.map { it.id }.distinct().size != items.size) {
            invalid("请选择 1–$limit 条不同的菜品。")
        }
    }

    private fun withReviewContext(scope: MenuScope, row: JsonNode): JsonNode {
        val args = scope.parameters + ("id" to row.uid("id"))
        return row.deepCopy<ObjectNode>().apply {
            set<JsonNode>("candidates", json.valueToTree(repo.rows("""
                SELECT to_jsonb(c) || jsonb_build_object('ocr_text',r.raw_text)
                FROM recognition_price_candidate c JOIN recognition_region r ON r.id=c.price_region_id
                WHERE c.merchant_id=:merchant AND c.store_id=:store AND c.review_item_id=:id
            """.trimIndent(), args)))
            put("review_touched", db.queryForObject("""
                SELECT EXISTS (SELECT 1 FROM recognition_review_audit WHERE merchant_id=:merchant AND store_id=:store AND item_id=:id)
            """.trimIndent(), args, Boolean::class.java) == true)
        }
    }

    private fun suggestedEdit(scope: MenuScope, row: JsonNode): ReviewEdit {
        val current = reviewEdit(scope, row)
        if (row.path("state").asText() != "draft" || row.path("review_touched").asBoolean() ||
            row.path("source_region_id").isNull) return current
        return ReviewSuggestions.prefill(current, row.path("sales_hint").asText(),
            row.path("reasons").map(JsonNode::asText), row.path("candidates").toList())
    }

    private fun canBulkConfirm(row: JsonNode, edit: ReviewEdit) = ReviewSuggestions.canBulkConfirm(edit,
        row.path("sales_hint").asText(), row.path("reasons").map(JsonNode::asText), row.path("review_touched").asBoolean())

    private fun validate(scope: MenuScope, row: JsonNode, edit: ReviewEdit, confirming: Boolean) {
        edit.details?.let(::productDetails)
        if (edit.description.orEmpty().length > 2000) invalid("商品描述与备注最多 2000 个字符。")
        if (edit.name.length > 120 || edit.skus.size > 60 || edit.mode !in setOf("fixed","variant") ||
            edit.unit.orEmpty().length > 24 || edit.salesUnit.orEmpty().length > 24 || edit.portion?.content.orEmpty().length > 1000 ||
            edit.skus.any { it.name.length > 120 || it.unit.length > 24 }) invalid("校对内容长度或规格模式无效。")
        relations.validate(scope, edit, confirming && !edit.draftOnly)
        edit.categoryId?.let { if (!repo.category(scope, it).path("archived_at").isNull) invalid("请选择有效分类。") }
        CentralPriceRules.validate(edit.amount)
        edit.skus.forEach { CentralPriceRules.validate(it.amount) }
        val candidates = repo.rows("""
            SELECT to_jsonb(c) || jsonb_build_object('ocr_text',r.raw_text)
                FROM recognition_price_candidate c JOIN recognition_region r ON r.id=c.price_region_id
                WHERE c.merchant_id=:merchant AND c.store_id=:store AND c.review_item_id=:id
        """.trimIndent(), scope.parameters + ("id" to row.uid("id"))).associateBy { it.uid("id") }
        val choices = listOfNotNull(edit.candidateId) + edit.skus.mapNotNull { it.candidateId }
        if (choices.distinct().size != choices.size || choices.any { it !in candidates }) invalid("请选用本菜品不同的候选价格。")
        if (choices.any { candidates[it]?.path("price_role")?.asText() in setOf("weight","add_on") }) {
            invalid("原始称重价或附加价不可用作线上按份售价，请手动录入。")
        }
        if (!confirming) return
        val hint = row.path("sales_hint").asText()
        if (hint == "add_on") invalid("请先将加料关联到主菜。")
        if (edit.name.isBlank()) invalid("请填写菜名。")
        if (edit.mode == "fixed" && edit.skus.isNotEmpty() || edit.mode == "variant" &&
            (edit.unit != null || edit.amount != null || edit.candidateId != null)) invalid("销售方式与价格栏不一致。")
        if (edit.draftOnly) {
            if (edit.amount != null || edit.skus.any { it.amount != null }) invalid("待补充草稿请留空线上售价。")
            return
        }
        if (hint == "combo" && edit.combo.isEmpty()) invalid("请确认套餐组成，或保存为待补充草稿。")
        if (hint == "measured") {
            val p = edit.portion ?: invalid("请确认线上每份内容和份量。")
            val q = p.quantity
            if (p.content.isBlank() || p.unit.isBlank() || p.unit.length > 24 || q == null || q.signum() <= 0 ||
                q.scale() > 6 || q.precision() - q.scale() > 12 || choices.isNotEmpty() ||
                (if (edit.mode == "fixed") edit.unit !in servingUnits else edit.skus.any { it.unit !in servingUnits })) {
                invalid("请手动确认每份内容、份量、单位及线上售价。")
            }
        }
        if (edit.mode == "fixed" && !CentralPriceRules.known(edit.amount, edit.unit)) invalid("请确认线上价格和计价单位，或保存为待补充。")
        if (edit.mode == "variant" && (edit.skus.isEmpty() || edit.skus.any {
                !it.confirmed || it.name.isBlank() || it.unit.isBlank() || (hint == "measured" && it.amount == null)
            } || edit.skus.map { nameKey(it.name) }.distinct().size != edit.skus.size)) {
            invalid("请分别确认规格名称和单位，规格名称不得重复。未知价格可留空。")
        }
    }

    private fun item(scope: MenuScope, task: UUID, id: UUID) = findItem(scope, task, id) ?: missing()

    private fun findItem(scope: MenuScope, task: UUID, id: UUID) = repo.rows("""
        SELECT to_jsonb(r) FROM recognition_review_item r
        WHERE merchant_id=:merchant AND store_id=:store AND task_id=:task AND id=:id
    """.trimIndent(), scope.parameters + mapOf("task" to task, "id" to id)).singleOrNull()

    private fun requireOpen(scope: MenuScope, task: UUID): JsonNode {
        val entry = tasks.entry(scope, task, lock = true)
        tasks.lockWritableTarget(scope, entry)
        if (entry.path("status").asText() == "canceled") {
            conflict("RECOGNITION_CANCELED", "识别任务已取消，已有校对证据仍可查看。")
        }
        return entry
    }

    private fun edit(row: JsonNode) = json.treeToValue(row.path("edit"), ReviewEdit::class.java)

    private fun write(scope: MenuScope, task: UUID, row: JsonNode, state: String, edit: ReviewEdit, action: String,
        product: UUID? = null, relation: ObjectNode? = null, hints: List<JsonNode> = row.path("relation_hints").toList()) {
        val args = scope.parameters + mapOf("task" to task, "id" to row.uid("id"), "state" to state,
            "edit" to json.writeValueAsString(edit), "product" to product, "version" to row.path("version").asLong(),
            "relations" to json.writeValueAsString(hints.filterNot {
                relation?.path("kind")?.asText() == "add_on_target" && it.path("kind").asText() == "add_on_target"
            } + listOfNotNull(relation)))
        val changed = db.update("""
            UPDATE recognition_review_item SET state=:state,edit=CAST(:edit AS jsonb),product_id=:product,
              relation_hints=CAST(:relations AS jsonb),
              updated_at=now(),version=version+1
            WHERE merchant_id=:merchant AND store_id=:store AND task_id=:task AND id=:id AND version=:version
        """.trimIndent(), args)
        if (changed != 1) conflict("MENU_VERSION_CONFLICT", "记录已更新，请刷新后再操作。")
        val after = item(scope, task, row.uid("id"))
        db.update("""
            INSERT INTO recognition_review_audit (id,merchant_id,store_id,item_id,actor_id,action,before_value,after_value)
            VALUES (:event,:merchant,:store,:id,:actor,:action,CAST(:before AS jsonb),CAST(:after AS jsonb))
        """.trimIndent(), args + mapOf("event" to UUID.randomUUID(), "action" to action, "before" to row.toString(), "after" to after.toString()))
    }

    private fun nameKey(value: String) = Normalizer.normalize(value, Normalizer.Form.NFKC).filterNot(Char::isWhitespace).lowercase(Locale.ROOT)
    private val servingUnits = setOf("份","碗","盒","例")
}
