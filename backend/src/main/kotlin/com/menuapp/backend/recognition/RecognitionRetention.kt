package com.menuapp.backend.recognition

import com.menuapp.backend.imageimport.ImportObjectStore
import com.menuapp.backend.menu.MenuRepository
import org.slf4j.LoggerFactory
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.context.annotation.Profile
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component
import org.springframework.transaction.support.TransactionTemplate
import java.io.IOException
import java.util.UUID

@Component
@Profile("local-menu & !prod & !production")
@ConditionalOnProperty(name = ["menu.recognition.enabled", "menu.import.enabled", "menu.database.enabled"], havingValue = "true")
internal class RecognitionRetention(
    private val repo: MenuRepository,
    private val transactions: TransactionTemplate,
    private val objects: ImportObjectStore,
) {
    private val db get() = repo.db
    private val logger = LoggerFactory.getLogger(javaClass)

    @Scheduled(initialDelay = 60_000, fixedDelay = 60_000)
    fun sweep() {
        transactions.executeWithoutResult {
            repo.rows("""
                WITH completed AS (
                    SELECT t.id, row_number() OVER (PARTITION BY t.merchant_id,t.store_id,t.target_menu_id
                        ORDER BY GREATEST(t.updated_at, edits.last_edit) DESC,t.id DESC) AS position
                    FROM recognition_task t
                    LEFT JOIN LATERAL (SELECT max(r.updated_at) AS last_edit FROM recognition_review_item r
                        WHERE r.task_id=t.id) edits ON true
                    WHERE t.target_menu_id IS NOT NULL AND t.status IN ('succeeded','partial')
                      AND NOT EXISTS (SELECT 1 FROM recognition_review_item r
                          WHERE r.task_id=t.id AND r.state NOT IN ('saved','deleted'))
                )
                SELECT to_jsonb(t) FROM recognition_task t LEFT JOIN completed c ON c.id=t.id
                WHERE c.position > 8 OR (
                    c.position IS NULL AND t.import_session_id IS NOT NULL AND
                    t.updated_at < now() - interval '30 days' AND NOT EXISTS (
                        SELECT 1 FROM recognition_review_item r WHERE r.task_id=t.id AND r.updated_at >= now() - interval '30 days'
                    ) AND NOT EXISTS (
                        SELECT 1 FROM recognition_page p WHERE p.task_id=t.id AND p.lease_until > now()
                    )
                )
                ORDER BY t.updated_at,t.id LIMIT 16 FOR UPDATE OF t SKIP LOCKED
            """.trimIndent(), emptyMap()).forEach { task ->
                val id = task.uid("id")
                val session = task.optionalUid("import_session_id")
                if (session != null) lockImport(session)
                purgeTask(id)
                if (session != null) purgeImport(session)
            }

            repo.rows("""
                SELECT to_jsonb(i.id) FROM import_session i
                WHERE i.updated_at < now() - interval '30 days'
                  AND NOT EXISTS (SELECT 1 FROM recognition_task t WHERE t.import_session_id=i.id)
                ORDER BY i.updated_at,i.id LIMIT 16 FOR UPDATE SKIP LOCKED
            """.trimIndent(), emptyMap()).forEach { purgeImport(UUID.fromString(it.asText())) }

            db.update("""
                UPDATE source_asset a SET retained_recognition_evidence=true
                WHERE NOT a.retained_recognition_evidence AND EXISTS (
                    SELECT 1 FROM recognition_asset_cleanup q WHERE q.asset_id IN (a.id,a.original_asset_id)
                )
            """.trimIndent(), emptyMap<String, Any>())
            db.update("""
                WITH pending AS (
                    SELECT q.asset_id FROM recognition_asset_cleanup q WHERE q.object_key IS NULL
                    ORDER BY q.checked_at NULLS FIRST,q.asset_id LIMIT 64 FOR UPDATE SKIP LOCKED
                ), eligible AS (
                    SELECT a.id FROM source_asset a JOIN pending p ON a.id=p.asset_id
                    WHERE a.object_key ~ '^imports/[0-9a-f-]+/[0-9a-f-]+/[0-9a-f-]+/[0-9a-f-]+$'
                      AND NOT EXISTS (SELECT 1 FROM import_page ip WHERE ip.source_asset_id=a.id)
                      AND NOT EXISTS (SELECT 1 FROM recognition_page r WHERE a.id IN (r.original_asset_id,r.processed_asset_id))
                      AND NOT EXISTS (SELECT 1 FROM recognition_ocr_attempt r WHERE r.asset_id=a.id)
                      AND NOT EXISTS (SELECT 1 FROM product d WHERE d.image_asset_id=a.id)
                      AND NOT EXISTS (SELECT 1 FROM platform_product_config d WHERE d.image_override_asset_id=a.id)
                      AND NOT EXISTS (SELECT 1 FROM source_asset child WHERE child.original_asset_id=a.id)
                ), removed AS (
                    DELETE FROM source_asset a USING eligible e WHERE a.id=e.id RETURNING a.id,a.object_key
                )
                UPDATE recognition_asset_cleanup q SET checked_at=now(),object_key=r.object_key
                FROM pending p LEFT JOIN removed r ON r.id=p.asset_id WHERE q.asset_id=p.asset_id
            """.trimIndent(), emptyMap<String, Any>())
        }

        repo.rows("""
            SELECT to_jsonb(q) FROM recognition_asset_cleanup q WHERE q.object_key IS NOT NULL
            ORDER BY q.checked_at,q.asset_id LIMIT 64
        """.trimIndent(), emptyMap()).forEach { row ->
            try {
                objects.deleteRetainedImport(row["object_key"].asText())
                db.update("DELETE FROM recognition_asset_cleanup WHERE asset_id=:id",
                    mapOf("id" to row.uid("asset_id")))
            } catch (_: IOException) {
                logger.warn("Could not remove an expired recognition image; retained the cleanup entry")
            }
        }
    }

    private fun lockImport(id: UUID) {
        db.queryForList("SELECT id FROM import_session WHERE id=:id FOR UPDATE", mapOf("id" to id))
    }

    private fun purgeTask(id: UUID) {
        val args = mapOf("task" to id)
        val pages = "SELECT id FROM recognition_page WHERE task_id=:task"
        val regions = "SELECT id FROM recognition_region WHERE page_id IN ($pages)"
        val items = "SELECT id FROM recognition_review_item WHERE task_id=:task"
        val prices = "SELECT id FROM recognition_price_candidate WHERE review_item_id IN ($items) OR price_region_id IN ($regions) OR name_region_id IN ($regions)"

        db.update("""
            INSERT INTO recognition_asset_cleanup(asset_id)
            SELECT original_asset_id FROM recognition_page WHERE task_id=:task
            UNION SELECT processed_asset_id FROM recognition_page WHERE task_id=:task AND processed_asset_id IS NOT NULL
            UNION SELECT asset_id FROM recognition_ocr_attempt WHERE task_id=:task AND asset_id IS NOT NULL
            ON CONFLICT DO NOTHING
        """.trimIndent(), args)
        db.update("UPDATE product SET recognition_task_id=NULL WHERE recognition_task_id=:task", args)
        db.update("UPDATE product SET source_region_id=NULL WHERE source_region_id IN ($regions)", args)
        db.update("UPDATE reference_price SET candidate_id=NULL WHERE candidate_id IN ($prices)", args)
        db.update("UPDATE correction_record SET candidate_id=NULL WHERE candidate_id IN ($prices)", args)
        db.update("UPDATE correction_record SET region_id=NULL WHERE region_id IN ($regions)", args)
        db.update("DELETE FROM recognition_review_audit WHERE item_id IN ($items)", args)
        db.update("DELETE FROM recognition_price_candidate WHERE id IN ($prices)", args)
        db.update("DELETE FROM recognition_review_item WHERE task_id=:task", args)
        db.update("DELETE FROM recognition_semantic_attempt WHERE task_id=:task", args)
        db.update("DELETE FROM recognition_ocr_attempt WHERE task_id=:task", args)
        db.update("DELETE FROM recognition_region WHERE page_id IN ($pages)", args)
        db.update("DELETE FROM recognition_page WHERE task_id=:task", args)
        db.update("DELETE FROM recognition_task WHERE id=:task", args)
    }

    private fun purgeImport(id: UUID) {
        val args = mapOf("id" to id)
        db.update("""
            INSERT INTO recognition_asset_cleanup(asset_id)
            SELECT source_asset_id FROM import_page WHERE import_session_id=:id AND source_asset_id IS NOT NULL
            ON CONFLICT DO NOTHING
        """.trimIndent(), args)
        db.update("DELETE FROM import_page WHERE import_session_id=:id", args)
        db.update("DELETE FROM import_session WHERE id=:id", args)
    }
}
