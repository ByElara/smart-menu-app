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
        if (registered != null) {
            if (registered.uid("target_menu_id") != scope.menuId) conflict("RECOGNITION_MENU_CONTEXT", "该任务已关联同门店的另一菜单。")
            return task(scope, registered.uid("id"))
        }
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
        val params = scope.parameters + mapOf("id" to id, "source" to sourceId,
            "provider" to provider?.name, "engine" to provider?.version, "kind" to provider?.kind,
            "state" to if (provider == null) "waiting_provider" else "queued")
        db.update("""
            INSERT INTO recognition_task (id,merchant_id,store_id,requested_by,import_session_id,target_menu_id,status,
              provider_name,engine_version,provider_kind)
            VALUES (:id,:merchant,:store,:actor,:source,:menu,:state,:provider,:engine,:kind)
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
        WHERE t.merchant_id=:merchant AND t.store_id=:store AND t.target_menu_id=:menu AND i.client_session_id=:session
    """.trimIndent(), scope.parameters + ("session" to session)).singleOrNull()?.asText()?.let(UUID::fromString)

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    fun task(scope: MenuScope, id: UUID): Map<String, Any> {
        val entry = entry(scope, id)
        val pages = repo.rows("""
            SELECT to_jsonb(p) - 'lease_id' - 'lease_until' FROM recognition_page p
            WHERE merchant_id=:merchant AND store_id=:store AND task_id=:id ORDER BY page_no
        """.trimIndent(), scope.parameters + ("id" to id))
        return mapOf("task" to entry, "pages" to pages)
    }

    fun entry(scope: MenuScope, id: UUID, lock: Boolean = false): JsonNode = repo.rows("""
        SELECT to_jsonb(t) FROM recognition_task t
        WHERE merchant_id=:merchant AND store_id=:store AND target_menu_id=:menu AND id=:id
    """.trimIndent() + if (lock) " FOR UPDATE" else "", scope.parameters + ("id" to id)).singleOrNull() ?: missing()

    @Transactional
    fun retry(scope: MenuScope, id: UUID): Map<String, Any> {
        val old = entry(scope, id, lock = true)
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
        if (old.path("status").asText() in setOf("waiting_provider", "queued", "processing", "partial", "failed")) {
            db.update("""
                UPDATE recognition_task SET status='canceled',finished_at=now(),updated_at=now(),version=version+1
                WHERE id=:id
            """.trimIndent(), mapOf("id" to id))
            db.update("""
                UPDATE recognition_ocr_attempt SET finished_at=now(),error_code='TASK_CANCELED'
                WHERE task_id=:id AND finished_at IS NULL
            """.trimIndent(), mapOf("id" to id))
        }
        return task(scope, id)
    }

    @Transactional
    fun claim(identity: OcrIdentity): RecognitionPageWork? {
        val ids = mapOf("engine" to identity.version, "provider" to identity.name, "kind" to identity.kind)
        // Lock the parent first, as retry, cancel, and completion do.
        val selected = repo.rows("""
            SELECT to_jsonb(t) FROM recognition_task t
            WHERE t.status IN ('queued','processing') AND t.provider_name=:provider AND t.engine_version=:engine
              AND t.provider_kind=:kind AND EXISTS (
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
        val scope = MenuScope(selected.uid("merchant_id"), selected.uid("store_id"), selected.uid("target_menu_id"), selected.uid("requested_by"))
        val claim = UUID.randomUUID()
        val asset = page.uid("original_asset_id")
        val args = ids + scope.parameters + mapOf("task" to task, "page" to pageId, "claim" to claim, "asset" to asset)
        db.update("""
            UPDATE recognition_ocr_attempt SET error_code='PROCESS_INTERRUPTED',finished_at=now()
              WHERE page_id=:page AND finished_at IS NULL
        """.trimIndent(), args)
        db.update("""
            UPDATE recognition_page SET status='processing',lease_id=:claim,lease_until=now()+interval '90 seconds',
                updated_at=now(),version=version+1 WHERE id=:page
        """.trimIndent(), args)
        db.update("""
            UPDATE recognition_task SET status='processing',started_at=coalesce(started_at,now()),
                finished_at=NULL,updated_at=now(),version=version+1 WHERE id=:task
        """.trimIndent(), args)
        db.update("""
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
        val parent = entry(work.scope, work.task, lock = true)
        if (parent.path("status").asText() == "canceled") return
        val params = work.scope.parameters + mapOf("task" to work.task, "page" to work.page, "claim" to work.claim)
        val valid = db.queryForObject("""
            SELECT EXISTS (SELECT 1 FROM recognition_page WHERE id=:page AND lease_id=:claim AND status='processing')
        """.trimIndent(), params, Boolean::class.java)
        if (valid != true) return
        if (reply != null && failure == null) saveOutput(work, reply)
        db.update("""
            UPDATE recognition_ocr_attempt SET request_id=:request, raw_payload=:raw, layout=CAST(:layout AS jsonb),
                error_code=:error,finished_at=now() WHERE id=:claim
        """.trimIndent(), params + mapOf("request" to (reply?.requestId ?: failure?.requestId)?.take(160),
            "raw" to (reply?.rawPayload ?: failure?.rawPayload)?.takeIf { it.length <= 2_000_000 },
            "layout" to reply?.layout?.toString(), "error" to failure?.code?.take(100)))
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

    private fun saveOutput(work: RecognitionPageWork, reply: OcrReply) {
        val args = work.scope.parameters + mapOf("task" to work.task, "page" to work.page)
        val ids = reply.regions.mapIndexed { index, region ->
            val id = UUID.randomUUID()
            db.update("""
                INSERT INTO recognition_region (id,merchant_id,store_id,page_id,raw_text,polygon,confidence,reading_order)
                VALUES (:id,:merchant,:store,:page,:text,CAST(:polygon AS jsonb),:confidence,:ord)
            """.trimIndent(), args + mapOf("id" to id, "text" to region.text, "polygon" to json.writeValueAsString(region.polygon),
                "confidence" to region.confidence, "ord" to (region.readingOrder ?: index+1)))
            id
        }
        val uprightRegions = reply.regions.map { region ->
            region.previewPolygon?.let { region.copy(polygon = it) } ?: region
        }
        MenuPairing.pair(uprightRegions).forEach { dish ->
            val id = UUID.randomUUID()
            val sourceIds = (dish.regions + listOfNotNull(dish.categoryRegion) + dish.relations.map { it.region }).distinct()
                .map { ids[it] }
            val relationHints = dish.relations.map {
                mapOf("kind" to it.kind, "regionId" to ids[it.region], "rawText" to it.text)
            }
            db.update("""
                INSERT INTO recognition_review_item (id,merchant_id,store_id,task_id,page_id,source_region_id,source_regions,
                  raw_name,normalized_name,category_hint,sales_hint,reasons,edit,relation_hints)
                VALUES (:id,:merchant,:store,:task,:page,:region,CAST(:regions AS jsonb),:raw,:name,:category,:hint,
                  CAST(:reasons AS jsonb),CAST(:edit AS jsonb),CAST(:relationHints AS jsonb))
            """.trimIndent(), args + mapOf("id" to id, "region" to ids[dish.regions.first()], "regions" to json.writeValueAsString(sourceIds),
                "raw" to dish.rawName, "name" to dish.name, "category" to dish.category, "hint" to dish.hint,
                "reasons" to json.writeValueAsString(dish.reasons), "relationHints" to json.writeValueAsString(relationHints),
                "edit" to json.writeValueAsString(ReviewEdit(dish.name.take(120), mode = if (dish.hint == "variant") "variant" else "fixed"))))
            dish.prices.forEach { price ->
                db.update("""
                    INSERT INTO recognition_price_candidate (id,merchant_id,store_id,review_item_id,name_region_id,
                      price_region_id,raw_text,amount_minor,billing_unit,confidence,pairing_reason,price_role,suggested_spec)
                    VALUES (:price,:merchant,:store,:item,:name,:region,:text,:amount,:unit,:confidence,:reason,:role,:spec)
                """.trimIndent(), args + mapOf("price" to UUID.randomUUID(), "item" to id, "name" to ids[dish.regions.first()],
                    "region" to ids[price.region], "text" to price.text, "amount" to price.amount, "unit" to price.unit,
                    "confidence" to reply.regions[price.region].confidence, "reason" to price.reason, "role" to price.role,
                    "spec" to price.spec))
            }
        }
    }
}

internal fun JsonNode.uid(name: String): UUID = UUID.fromString(path(name).asText())
