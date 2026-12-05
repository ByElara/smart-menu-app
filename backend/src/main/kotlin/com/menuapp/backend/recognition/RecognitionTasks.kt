package com.menuapp.backend.recognition

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import com.menuapp.backend.imageimport.ImportObjectStore
import com.menuapp.backend.menu.*
import org.springframework.beans.factory.ObjectProvider
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.context.annotation.Profile
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Isolation
import org.springframework.transaction.annotation.Transactional
import java.time.Duration
import java.util.UUID

internal data class RecognitionPageWork(val task: UUID, val page: UUID, val scope: MenuScope, val claim: UUID,
    val request: OcrRequest, val key: String, val size: Long)

@Service
@Profile("local-menu & !prod & !production")
@ConditionalOnProperty(name = ["menu.recognition.enabled", "menu.import.enabled", "menu.database.enabled"], havingValue = "true")
internal class RecognitionTasks(
    private val repo: MenuRepository, private val objects: ImportObjectStore, private val json: ObjectMapper,
    private val providers: ObjectProvider<OcrProvider>,
) {
    private val db get() = repo.db

    @Transactional
    fun create(scope: MenuScope, client: UUID): Map<String, Any> {
        val source = repo.rows("""
            SELECT to_jsonb(x) FROM import_session x WHERE merchant_id=:merchant AND store_id=:store
              AND client_session_id=:client FOR UPDATE
        """.trimIndent(), scope.parameters + ("client" to client)).singleOrNull() ?: missing()
        val sourceId = source.uid("id")
        val registered = repo.rows("""
            SELECT to_jsonb(t) FROM recognition_task t WHERE merchant_id=:merchant AND store_id=:store AND import_session_id=:source
        """.trimIndent(), scope.parameters + ("source" to sourceId)).singleOrNull()
        if (registered != null) return task(scope, registered.uid("id"))
        if (!source.path("canceled_at").isNull) invalid("已取消的导入任务不能识别。")
        val pages = repo.rows("""
            SELECT to_jsonb(p) || jsonb_build_object('key',a.object_key,'asset_sha',a.sha256)
            FROM import_page p LEFT JOIN source_asset a ON a.id=p.source_asset_id
              AND a.merchant_id=p.merchant_id AND a.store_id=p.store_id
            WHERE p.merchant_id=:merchant AND p.store_id=:store AND p.import_session_id=:source ORDER BY p.page_no
        """.trimIndent(), scope.parameters + ("source" to sourceId))
        if (pages.isEmpty() || pages.any { it.path("key").isNull || it.path("asset_sha") != it.path("sha256") ||
                !objects.available(it.path("key").asText(), it.path("size_bytes").asLong()) }) {
            conflict("IMPORT_NOT_READY", "请先完成全部原图的上传及核验。")
        }
        val provider = providers.ifAvailable?.identity
        val id = UUID.randomUUID()
        val createsMenu = source.path("menu_intent").asText() == "NEW_MENU"
        val target = when (source.path("menu_intent").asText()) {
            "NEW_MENU" -> null
            "APPEND" -> source.uid("target_menu_id")
            else -> scope.menuId ?: invalid("旧导入缺少原菜单，请重新发起导入。")
        }
        if (target != null) repo.menu(scope.copy(menuId = target), lock = true)
        val params = scope.parameters + mapOf("id" to id, "source" to sourceId, "target" to target,
            "createsMenu" to createsMenu,
            "provider" to provider?.name, "engine" to provider?.version, "kind" to provider?.kind,
            "state" to if (provider == null) "waiting_provider" else "queued")
        db.update("""
            INSERT INTO recognition_task (id,merchant_id,store_id,requested_by,import_session_id,target_menu_id,status,
              provider_name,engine_version,provider_kind,creates_menu)
            VALUES (:id,:merchant,:store,:actor,:source,:target,:state,:provider,:engine,:kind,:createsMenu)
        """.trimIndent(), params)
        pages.forEach { page ->
            db.update("""
                INSERT INTO recognition_page (id,merchant_id,store_id,task_id,original_asset_id,page_no,
                  import_resource_id,original_sha256,stage)
                VALUES (:page,:merchant,:store,:id,:asset,:no,:resource,:sha,'ocr')
            """.trimIndent(), params + mapOf("page" to UUID.randomUUID(), "asset" to page.uid("source_asset_id"),
                "no" to page.path("page_no").asInt(), "resource" to page.uid("client_resource_id"),
                "sha" to page.path("sha256").asText()))
        }
        return task(scope, id)
    }

    fun byImport(scope: MenuScope, session: UUID) = task(scope, existing(scope, session) ?: missing())

    private fun existing(scope: MenuScope, session: UUID) = repo.rows("""
        SELECT to_jsonb(t.id) FROM recognition_task t JOIN import_session i ON i.id=t.import_session_id
        WHERE t.merchant_id=:merchant AND t.store_id=:store AND i.client_session_id=:session
    """.trimIndent(), scope.parameters + ("session" to session)).singleOrNull()?.asText()?.let(UUID::fromString)

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    fun task(scope: MenuScope, id: UUID): Map<String, Any> {
        val entry = entry(scope, id)
        val pages = repo.rows("""
            SELECT (to_jsonb(p) - 'lease_id' - 'lease_until') || jsonb_build_object(
                'semantic_provider',s.provider,
                'semantic_status',CASE WHEN s.status='succeeded' AND s.error_code='SEMANTIC_PARTIAL'
                    THEN 'partial' ELSE s.status END,'semantic_error',s.error_code)
            FROM recognition_page p LEFT JOIN recognition_semantic_attempt s
                ON s.merchant_id=p.merchant_id AND s.store_id=p.store_id AND s.task_id=p.task_id AND s.page_id=p.id
            WHERE p.merchant_id=:merchant AND p.store_id=:store AND p.task_id=:id ORDER BY p.page_no
        """.trimIndent(), scope.parameters + ("id" to id))
        return mapOf("task" to entry, "pages" to pages)
    }

    fun recent(scope: MenuScope): List<JsonNode> = repo.rows("""
        SELECT jsonb_build_object('id',t.id,'status',t.status,'created_at',t.created_at,
            'target_menu_id',t.target_menu_id,'client_session_id',i.client_session_id,'menu_name',
            COALESCE(m.name,i.proposed_menu_name), 'menu_deleted',m.deleted_at IS NOT NULL, 'candidate_count',
            (SELECT count(*) FROM recognition_review_item r WHERE r.task_id=t.id AND r.state<>'deleted'))
        FROM recognition_task t JOIN import_session i ON i.id=t.import_session_id
        LEFT JOIN master_menu m ON m.id=t.target_menu_id
        WHERE t.merchant_id=:merchant AND t.store_id=:store
        ORDER BY t.created_at DESC,t.id LIMIT 30
    """.trimIndent(), scope.parameters)

    fun entry(scope: MenuScope, id: UUID, lock: Boolean = false): JsonNode = repo.rows("""
        SELECT to_jsonb(t) || jsonb_build_object(
            'menu_name', COALESCE(m.name,i.proposed_menu_name), 'menu_deleted',m.deleted_at IS NOT NULL,
            'client_session_id',i.client_session_id)
        FROM recognition_task t LEFT JOIN import_session i ON i.id=t.import_session_id
        LEFT JOIN master_menu m ON m.id=t.target_menu_id
        WHERE t.merchant_id=:merchant AND t.store_id=:store AND t.id=:id
    """.trimIndent() + if (lock) " FOR UPDATE OF t" else "", scope.parameters + ("id" to id)).singleOrNull() ?: missing()

    fun lockWritableTarget(scope: MenuScope, task: JsonNode) {
        task.optionalUid("target_menu_id")?.let { repo.menu(scope.copy(menuId = it), lock = true) }
    }

    fun bindNewMenu(scope: MenuScope, task: UUID, menu: UUID) {
        val changed = db.update("""
            UPDATE recognition_task SET target_menu_id=:target,updated_at=now(),version=version+1
            WHERE merchant_id=:merchant AND store_id=:store AND id=:id AND creates_menu AND target_menu_id IS NULL
        """.trimIndent(), scope.parameters + mapOf("id" to task, "target" to menu))
        if (changed != 1) conflict("RECOGNITION_MENU_CONTEXT", "任务已绑定菜单，请刷新后重试。")
    }

    @Transactional
    fun retry(scope: MenuScope, id: UUID): Map<String, Any> {
        val old = entry(scope, id, lock = true)
        lockWritableTarget(scope, old)
        if (old.path("status").asText() !in setOf("waiting_provider", "failed", "partial")) return task(scope, id)
        val current = providers.ifAvailable?.identity ?: return task(scope, id)
        if (old.path("provider_name").asText(current.name) != current.name ||
            old.path("engine_version").asText(current.version) != current.version ||
            old.path("provider_kind").asText(current.kind) != current.kind) {
            conflict("OCR_PROVIDER_CHANGED", "需恢复原任务识别引擎及版本后重试。")
        }
        val args = scope.parameters + mapOf("id" to id, "provider" to current.name, "engine" to current.version, "kind" to current.kind)
        val reset = db.update("""
            UPDATE recognition_page SET status='queued',stage='ocr',error_code=NULL,retryable=NULL,
              updated_at=now(),version=version+1 WHERE task_id=:id AND merchant_id=:merchant AND store_id=:store
              AND status='failed' AND retryable IS DISTINCT FROM false
        """.trimIndent(), args)
        if (reset > 0 || old.path("status").asText() == "waiting_provider") {
            db.update("""
                UPDATE recognition_task SET status='queued',provider_name=:provider,engine_version=:engine,provider_kind=:kind,
                  finished_at=NULL,error_code=NULL,updated_at=now(),version=version+1
                WHERE id=:id AND merchant_id=:merchant AND store_id=:store
            """.trimIndent(), args)
        }
        return task(scope, id)
    }

    @Transactional
    fun cancel(scope: MenuScope, id: UUID): Map<String, Any> {
        val old = entry(scope, id, lock = true)
        lockWritableTarget(scope, old)
        if (old.path("status").asText() in setOf("waiting_provider", "queued", "processing", "partial", "failed")) {
            db.update("""
                UPDATE recognition_task SET status='canceled',finished_at=now(),updated_at=now(),version=version+1
                WHERE id=:id
            """.trimIndent(), mapOf("id" to id))
            db.update("""
                UPDATE recognition_ocr_attempt SET finished_at=now(),error_code='TASK_CANCELED'
                WHERE task_id=:id AND finished_at IS NULL
            """.trimIndent(), mapOf("id" to id))
            db.update("""
                UPDATE recognition_semantic_attempt SET status='canceled',finished_at=now(),error_code='TASK_CANCELED'
                WHERE merchant_id=:merchant AND store_id=:store AND task_id=:id AND status='running'
            """.trimIndent(), scope.parameters + ("id" to id))
        }
        return task(scope, id)
    }

    @Transactional
    fun claim(identity: OcrIdentity, leaseDuration: Duration = Duration.ofSeconds(90)): RecognitionPageWork? {
        val ids = mapOf("engine" to identity.version, "provider" to identity.name, "kind" to identity.kind)
        // Lock the parent first, as retry, cancel, and completion do.
        val selected = repo.rows("""
            SELECT to_jsonb(t) FROM recognition_task t
            WHERE t.status IN ('queued','processing') AND t.provider_name=:provider AND t.engine_version=:engine
              AND t.provider_kind=:kind AND NOT EXISTS (
                SELECT 1 FROM master_menu m WHERE m.id=t.target_menu_id AND m.deleted_at IS NOT NULL)
              AND EXISTS (
                SELECT 1 FROM recognition_page p WHERE p.task_id=t.id
                  AND (p.status='queued' OR (p.status='processing' AND p.lease_until<now())))
            ORDER BY t.created_at,t.id LIMIT 1 FOR UPDATE SKIP LOCKED
        """.trimIndent(), ids).singleOrNull() ?: return null
        val task = selected.uid("id")
        val page = repo.rows("""
            SELECT to_jsonb(p) || jsonb_build_object('key',a.object_key,'width',a.width,'height',a.height,
                'mime',i.mime_type,'orientation',i.orientation,'size',i.size_bytes) FROM recognition_page p
            JOIN source_asset a ON a.id=p.original_asset_id
            JOIN import_page i ON i.import_session_id=:source AND i.client_resource_id=p.import_resource_id
            WHERE p.task_id=:id AND (p.status='queued' OR (p.status='processing' AND p.lease_until<now()))
            ORDER BY p.page_no LIMIT 1
        """.trimIndent(), mapOf("id" to task, "source" to selected.uid("import_session_id"))).singleOrNull() ?: return null
        val pageId = page.uid("id")
        val scope = MenuScope(selected.uid("merchant_id"), selected.uid("store_id"), selected.optionalUid("target_menu_id"), selected.uid("requested_by"))
        val claim = UUID.randomUUID()
        val asset = page.uid("original_asset_id")
        val args = ids + scope.parameters + mapOf("task" to task, "page" to pageId, "claim" to claim, "asset" to asset)
        db.update("""
            UPDATE recognition_ocr_attempt SET error_code='PROCESS_INTERRUPTED',finished_at=now()
              WHERE page_id=:page AND finished_at IS NULL
        """.trimIndent(), args)
        db.update("""
            UPDATE recognition_page SET status='processing',lease_id=:claim,
                lease_until=now()+(:leaseSeconds * interval '1 second'),
                updated_at=now(),version=version+1 WHERE id=:page
        """.trimIndent(), args + ("leaseSeconds" to leaseDuration.seconds))
        db.update("""
            UPDATE recognition_task SET status='processing',started_at=coalesce(started_at,now()),
                finished_at=NULL,updated_at=now(),version=version+1 WHERE id=:task
        """.trimIndent(), args)
        if (page.path("stage").asText() != "pairing") db.update("""
            INSERT INTO recognition_ocr_attempt (id,merchant_id,store_id,task_id,page_id,asset_id,provider_name,provider_version,provider_kind)
            VALUES (:claim,:merchant,:store,:task,:page,:asset,:provider,:engine,:kind)
        """.trimIndent(), args)
        val number = requireNotNull(db.queryForObject(
            "SELECT count(*) FROM recognition_ocr_attempt WHERE page_id=:page", args, Int::class.java,
        ))
        val key = page.path("key").asText()
        val image = OcrImage(asset, page.path("original_sha256").asText(),
            page.path("mime").asText(), page.path("width").asInt(),page.path("height").asInt(),
            page.path("orientation").asInt(), objects.open(key))
        return RecognitionPageWork(task, pageId, scope, claim, OcrRequest(task, pageId, page.path("page_no").asInt(),
            claim, number, image), key, page.path("size").asLong())
    }

    @Transactional
    fun complete(work: RecognitionPageWork, reply: OcrReply?, failure: OcrFailure?) {
        if (!ownsPage(work)) return
        if (reply != null && failure == null) {
            val evidence = saveEvidence(work, reply)
            val anchored = MenuPairing.denseOutput(evidence, reply.layout)
            val originals = MenuPairing.denseOriginalCount(reply.layout, evidence.size)?.let(evidence::take) ?: evidence
            saveCandidates(work, evidence, anchored?.dishes ?: rules(originals))
        }
        finishOcr(work, reply, failure)
        finishPage(work, failure)
    }

    @Transactional
    fun prepareSemantic(work: RecognitionPageWork, reply: OcrReply, route: SemanticRoute,
        leaseSeconds: Long = 90): SemanticPage? {
        if (!ownsPage(work)) return null
        val evidence = saveEvidence(work, reply)
        finishOcr(work, reply, null)
        val args = work.parameters() + mapOf("provider" to route.provider, "model" to route.model,
            "prompt" to SEMANTIC_PROMPT, "contract" to SEMANTIC_CONTRACT)
        db.update("""
            INSERT INTO recognition_semantic_attempt (id,merchant_id,store_id,task_id,page_id,model_id,prompt_version,
                contract_version,provider,status)
            VALUES (:claim,:merchant,:store,:task,:page,:model,:prompt,:contract,:provider,'running')
        """.trimIndent(), args)
        db.update("""
            UPDATE recognition_page SET stage='pairing',lease_until=now()+(:leaseSeconds * interval '1 second'),
                updated_at=now(),version=version+1
            WHERE id=:page AND lease_id=:claim
        """.trimIndent(), args + ("leaseSeconds" to leaseSeconds))
        return semanticPage(work, evidence)
    }

    @Transactional(readOnly = true)
    fun interruptedSemantic(work: RecognitionPageWork): SemanticPage? {
        val args = work.parameters()
        val saved = db.queryForObject("""
            SELECT EXISTS (SELECT 1 FROM recognition_semantic_attempt
                WHERE merchant_id=:merchant AND store_id=:store AND task_id=:task AND page_id=:page AND status='running')
        """.trimIndent(), args, Boolean::class.java)
        if (saved != true) return null
        val regions = repo.rows("""
            SELECT to_jsonb(r) FROM recognition_region r
            WHERE merchant_id=:merchant AND store_id=:store AND page_id=:page ORDER BY reading_order,id
        """.trimIndent(), args).map { row ->
            fun points(field: String) = row.path(field).map { OcrPoint(it.path("x").asDouble(), it.path("y").asDouble()) }
            SemanticRegion(row.uid("id"), OcrRegion(row.path("raw_text").asText(), points("polygon"),
                row.path("confidence").takeUnless(JsonNode::isNull)?.asDouble(), row.path("reading_order").asInt(),
                points("preview_polygon").takeIf(List<OcrPoint>::isNotEmpty)))
        }
        return semanticPage(work, regions)
    }

    fun replayPriceAnchoredOutput(work: RecognitionPageWork, page: SemanticPage): SemanticOutput? {
        val layout = repo.rows("""
            SELECT layout FROM recognition_ocr_attempt
                WHERE page_id=:page AND merchant_id=:merchant AND store_id=:store AND error_code IS NULL
                AND layout->>'priceAnchoredRows'='true'
                ORDER BY finished_at DESC, id LIMIT 1
        """.trimIndent(), work.parameters()).singleOrNull()
        return MenuPairing.denseOutput(page.regions, layout)
    }

    @Transactional(readOnly = true)
    fun canSendSemantic(work: RecognitionPageWork): Boolean {
        return db.queryForObject("""
            SELECT EXISTS (
                SELECT 1 FROM recognition_task t JOIN recognition_page p ON p.task_id=t.id
                WHERE t.id=:task AND t.merchant_id=:merchant AND t.store_id=:store AND t.status='processing'
                  AND p.id=:page AND p.status='processing' AND p.lease_id=:claim AND p.lease_until>now()
                  AND NOT EXISTS (SELECT 1 FROM master_menu m WHERE m.id=t.target_menu_id AND m.deleted_at IS NOT NULL)
            )
        """.trimIndent(), work.parameters(), Boolean::class.java) == true
    }

    @Transactional
    fun finishSemantic(work: RecognitionPageWork, page: SemanticPage, result: SemanticResult) {
        if (!ownsPage(work)) return
        val dishes = result.output?.dishes ?: rules(page.regions)
        val summary = buildMap {
            put("item_count", dishes.size)
            put("unassigned_region_ids", result.output?.unassigned.orEmpty())
            put("candidate_source", when {
                dishes.any { "PRICE_ANCHORED_ROW" in it.dish.reasons } -> "price_anchored"
                result.output == null -> "rules"
                else -> "semantic"
            })
            result.diagnostic?.let { put("diagnostic", mapOf("code" to it.code, "field_path" to it.fieldPath)) }
            if (result.batches.isNotEmpty()) put("batches", result.batches)
        }
        val args = work.parameters() + mapOf("state" to result.status, "request" to result.call.requestId,
            "input" to result.call.inputTokens, "output" to result.call.outputTokens, "duration" to result.elapsed,
            "error" to result.call.error, "summary" to json.writeValueAsString(summary))
        val updated = db.update("""
            UPDATE recognition_semantic_attempt SET status=:state,request_id=:request,input_tokens=:input,
                output_tokens=:output,duration_ms=:duration,error_code=:error,summary=CAST(:summary AS jsonb),finished_at=now()
            WHERE merchant_id=:merchant AND store_id=:store AND task_id=:task AND page_id=:page AND status='running'
        """.trimIndent(), args)
        if (updated != 1) return
        saveCandidates(work, page.regions, dishes)
        finishPage(work, null)
    }

    private fun ownsPage(work: RecognitionPageWork): Boolean {
        val parent = entry(work.scope, work.task, lock = true)
        if (parent.path("status").asText() == "canceled" || parent.path("menu_deleted").asBoolean()) return false
        return db.queryForObject("""
            SELECT EXISTS (SELECT 1 FROM recognition_page WHERE id=:page AND lease_id=:claim AND status='processing')
        """.trimIndent(), work.parameters(), Boolean::class.java) == true
    }

    private fun finishOcr(work: RecognitionPageWork, reply: OcrReply?, failure: OcrFailure?) {
        db.update("""
            UPDATE recognition_ocr_attempt SET request_id=:request, raw_payload=:raw, layout=CAST(:layout AS jsonb),
                error_code=:error,finished_at=now() WHERE id=:claim
        """.trimIndent(), work.parameters() + mapOf("request" to (reply?.requestId ?: failure?.requestId)?.take(160),
            "raw" to (reply?.rawPayload ?: failure?.rawPayload)?.takeIf { it.length <= 2_000_000 },
            "layout" to reply?.layout?.toString(), "error" to failure?.code?.take(100)))
    }

    private fun finishPage(work: RecognitionPageWork, failure: OcrFailure?) {
        val params = work.parameters()
        db.update("""
            UPDATE recognition_page SET status=:state,stage=:stage,error_code=:error,retryable=:retry,lease_id=NULL,
                lease_until=NULL,updated_at=now(),version=version+1 WHERE id=:page
        """.trimIndent(), params + mapOf("state" to if (failure == null) "succeeded" else "failed",
            "stage" to if (failure == null) "done" else "ocr", "error" to failure?.code?.take(100), "retry" to failure?.retryable))
        val states = db.queryForList("SELECT status FROM recognition_page WHERE task_id=:task", params, String::class.java)
        val state = when {
            states.any { it == "processing" || it == "queued" } -> "processing"
            states.all { it == "succeeded" } -> "succeeded"
            states.any { it == "succeeded" } -> "partial"
            else -> "failed"
        }
        db.update("""
            UPDATE recognition_task SET status=:state,finished_at=CASE WHEN :state='processing' THEN NULL ELSE now() END,
                updated_at=now(),version=version+1 WHERE id=:task
        """.trimIndent(), params + ("state" to state))
    }

    private fun RecognitionPageWork.parameters() = scope.parameters + mapOf("task" to task, "page" to page, "claim" to claim)

    private fun semanticPage(work: RecognitionPageWork, evidence: List<SemanticRegion>): SemanticPage {
        val image = work.request.image
        val swapped = image.orientation in 5..8
        return SemanticPage(work.request.pageNumber, if (swapped) image.height else image.width,
            if (swapped) image.width else image.height, evidence)
    }

    private fun saveEvidence(work: RecognitionPageWork, reply: OcrReply): List<SemanticRegion> {
        val args = work.parameters()
        return reply.regions.mapIndexed { index, region ->
            val id = UUID.randomUUID()
            val order = region.readingOrder ?: index + 1
            db.update("""
                INSERT INTO recognition_region (id,merchant_id,store_id,page_id,raw_text,polygon,preview_polygon,confidence,reading_order)
                VALUES (:id,:merchant,:store,:page,:text,CAST(:polygon AS jsonb),CAST(:preview AS jsonb),:confidence,:ord)
            """.trimIndent(), args + mapOf("id" to id, "text" to region.text, "polygon" to json.writeValueAsString(region.polygon),
                "preview" to region.previewPolygon?.let(json::writeValueAsString), "confidence" to region.confidence, "ord" to order))
            SemanticRegion(id, region.copy(readingOrder = order))
        }
    }

    private fun rules(evidence: List<SemanticRegion>): List<SemanticDish> {
        val uprightRegions = evidence.map { it.ocr }.map { region ->
            region.previewPolygon?.let { region.copy(polygon = it) } ?: region
        }
        return MenuPairing.pair(uprightRegions).map(::SemanticDish)
    }

    private fun saveCandidates(work: RecognitionPageWork, evidence: List<SemanticRegion>, dishes: List<SemanticDish>) {
        val args = work.parameters()
        val ids = evidence.map { it.id }
        dishes.forEach { candidate ->
            val dish = candidate.dish
            val id = UUID.randomUUID()
            val semanticallyPaired = "SEMANTIC_EVIDENCE" in dish.reasons
            val sourceIds = (dish.regions + listOfNotNull(dish.categoryRegion) +
                dish.prices.takeIf { semanticallyPaired }.orEmpty().flatMap { listOf(it.region) + it.specRegions } +
                dish.relations.flatMap { listOf(it.region) + it.evidence }).distinct()
                .map { ids[it] }
            val relationHints = dish.relations.map {
                mapOf("kind" to it.kind, "regionId" to ids[it.region], "rawText" to it.text,
                    "evidenceIds" to it.evidence.distinct().map(ids::get), "details" to it.details)
            }
            val prices = dish.prices.map { UUID.randomUUID() to it }
            val variant = dish.hint == "variant"
            val skus = if (!variant || !semanticallyPaired) emptyList() else prices.mapNotNull { (priceId, price) ->
                price.spec?.takeIf { price.role == "sale" }?.let { ReviewSku(it, price.unit.orEmpty(), price.amount, priceId) }
            }
            val edit = ReviewEdit(dish.name.take(120), mode = if (variant) "variant" else "fixed", skus = skus,
                combo = candidate.comboDraft, optionGroups = candidate.optionDraft, details = candidate.details)
            db.update("""
                INSERT INTO recognition_review_item (id,merchant_id,store_id,task_id,page_id,source_region_id,source_regions,
                  raw_name,normalized_name,category_hint,sales_hint,reasons,edit,relation_hints)
                VALUES (:id,:merchant,:store,:task,:page,:region,CAST(:regions AS jsonb),:raw,:name,:category,:hint,
                  CAST(:reasons AS jsonb),CAST(:edit AS jsonb),CAST(:relationHints AS jsonb))
            """.trimIndent(), args + mapOf("id" to id, "region" to ids[dish.regions.first()], "regions" to json.writeValueAsString(sourceIds),
                "raw" to dish.rawName, "name" to dish.name, "category" to dish.category, "hint" to dish.hint,
                "reasons" to json.writeValueAsString(dish.reasons), "relationHints" to json.writeValueAsString(relationHints),
                "edit" to json.writeValueAsString(edit)))
            prices.forEach { (priceId, price) ->
                db.update("""
                    INSERT INTO recognition_price_candidate (id,merchant_id,store_id,review_item_id,name_region_id,
                      price_region_id,raw_text,amount_minor,billing_unit,confidence,pairing_reason,price_role,suggested_spec)
                    VALUES (:price,:merchant,:store,:item,:name,:region,:text,:amount,:unit,:confidence,:reason,:role,:spec)
                """.trimIndent(), args + mapOf("price" to priceId, "item" to id, "name" to ids[dish.regions.first()],
                    "region" to ids[price.region], "text" to price.text, "amount" to price.amount, "unit" to price.unit,
                    "confidence" to evidence[price.region].ocr.confidence, "reason" to price.reason, "role" to price.role,
                    "spec" to price.spec))
            }
        }
    }
}

internal fun JsonNode.uid(name: String): UUID = UUID.fromString(path(name).asText())

internal fun JsonNode.optionalUid(name: String): UUID? = path(name).textValue()?.let(UUID::fromString)
