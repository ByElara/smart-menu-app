package com.menuapp.backend.imageimport

import com.menuapp.backend.menu.MenuProblem
import com.menuapp.backend.menu.MenuScope
import com.menuapp.backend.menu.conflict
import com.menuapp.backend.menu.invalid
import com.menuapp.backend.menu.missing
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.context.annotation.Profile
import org.springframework.http.HttpStatus
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Isolation
import org.springframework.transaction.annotation.Transactional
import java.io.IOException
import java.io.InputStream
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit
import java.util.UUID

@Service
@Profile("local-menu & !prod & !production")
@ConditionalOnProperty(name = ["menu.import.enabled", "menu.database.enabled"], havingValue = "true")
internal class ImportService(private val db: NamedParameterJdbcTemplate, private val objects: ImportObjectStore) {
    private data class Session(val id: UUID, val canceled: Boolean, val intent: ImportIntent?)

    @Transactional
    fun register(scope: MenuScope, client: UUID, manifest: ImportManifest): ImportSessionState {
        val pages = manifest.pages.map { it.copy(addedAt = it.addedAt.truncatedTo(ChronoUnit.MILLIS)) }
        if (pages.isEmpty() || pages.size > 30) invalid("每次可提交 1 到 30 张图片。")
        if (pages.map { it.resourceId }.toSet().size != pages.size || pages.map { it.sha256 }.toSet().size != pages.size) {
            invalid("同一次导入不能包含重复图片。")
        }
        pages.forEach(::validate)
        val intent = manifest.intent?.let {
            val name = it.menuName?.trim()?.takeIf(String::isNotEmpty)
            if (name != null && name.length > 120) invalid("菜单名称最多 120 个字符。")
            when (it.mode) {
                "NEW_MENU" -> if (it.menuId != null) invalid("新菜单不能指定已有菜单。")
                "APPEND" -> {
                    if (it.menuId == null || name != null) invalid("追加识别必须指定目标菜单。")
                    val found = db.queryForObject("""
                        SELECT EXISTS (SELECT 1 FROM master_menu
                            WHERE merchant_id=:merchant AND store_id=:store AND id=:target AND deleted_at IS NULL)
                    """.trimIndent(), scope.parameters + ("target" to it.menuId), Boolean::class.java)
                    if (found != true) missing()
                }
                else -> invalid("导入的菜单归属无效。")
            }
            it.copy(menuName = name)
        }
        val generated = UUID.randomUUID()
        val inserted = db.update("""
            INSERT INTO import_session (id,merchant_id,store_id,client_session_id,created_by,menu_intent,target_menu_id,proposed_menu_name)
            VALUES (:id,:merchant,:store,:client,:actor,:intent,:target,:name)
            ON CONFLICT (merchant_id,store_id,client_session_id) DO NOTHING
        """.trimIndent(), scope.parameters + mapOf("id" to generated, "client" to client,
            "intent" to intent?.mode, "target" to intent?.menuId, "name" to intent?.menuName))
        val session = requireSession(scope, client, lock = true)
        val stored = pages(scope, session.id)
        if (session.canceled) conflict("IMPORT_CANCELED", "该导入任务已取消。")
        if (inserted == 1) {
            pages.forEachIndexed { index, page ->
                db.update("""
                    INSERT INTO import_page (id,merchant_id,store_id,import_session_id,client_resource_id,page_no,source,
                        mime_type,size_bytes,width,height,orientation,sha256,added_at)
                    VALUES (:id,:merchant,:store,:session,:resource,:no,:source,:mime,:bytes,:width,:height,:orientation,:sha,:added)
                """.trimIndent(), scope.parameters + mapOf("id" to UUID.randomUUID(), "session" to session.id,
                    "resource" to page.resourceId, "no" to index + 1, "source" to page.source, "mime" to page.mimeType,
                    "bytes" to page.sizeBytes, "width" to page.width, "height" to page.height, "orientation" to page.orientation,
                    "sha" to page.sha256, "added" to page.addedAt.atOffset(ZoneOffset.UTC)))
            }
        } else if (stored.map { it.input } != pages || (intent != null && session.intent != intent) ||
            (intent == null && session.intent != null)) {
            conflict("IMPORT_MANIFEST_CHANGED", "上传清单已锁定，请恢复该任务或新建导入。")
        }
        return toState(client, session, pages(scope, session.id))
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    fun status(scope: MenuScope, client: UUID): ImportSessionState {
        val session = requireSession(scope, client)
        return toState(client, session, pages(scope, session.id))
    }

    @Transactional
    fun upload(scope: MenuScope, client: UUID, resource: UUID, hash: String, stream: InputStream): ImportPageState {
        val session = requireSession(scope, client, lock = true)
        if (session.canceled) conflict("IMPORT_CANCELED", "该导入任务已取消。")
        val page = pages(scope, session.id).firstOrNull { it.input.resourceId == resource } ?: missing()
        if (page.input.sha256 != hash) conflict("IMPORT_HASH_MISMATCH", "图片校验值与登记清单不符。")
        val before = page.state()
        if (before.uploaded) return before
        val key = page.objectKey ?: "imports/${scope.merchantId}/${scope.storeId}/${session.id}/${page.id}"
        try {
            objects.store(key, page.input, stream)
        } catch (_: IOException) {
            throw MenuProblem(HttpStatus.SERVICE_UNAVAILABLE, "IMPORT_STORAGE_UNAVAILABLE", "图片保存中断，请核实状态后重试。")
        }
        val asset = page.assetId ?: UUID.randomUUID()
        if (page.assetId == null) {
            val args = scope.parameters + mapOf("id" to asset, "key" to key, "sha" to hash, "w" to page.input.width,
                "h" to page.input.height, "orientation" to page.input.orientation, "page" to page.id, "sid" to session.id)
            db.update("""
                INSERT INTO source_asset (id,merchant_id,store_id,object_key,kind,sha256,width,height,transform)
                VALUES (:id,:merchant,:store,:key,'original',:sha,:w,:h,jsonb_build_object('exif_orientation',CAST(:orientation AS integer)))
            """.trimIndent(), args)
            db.update("""
                UPDATE import_page SET source_asset_id=:id,updated_at=now(),version=version+1
                WHERE merchant_id=:merchant AND store_id=:store AND import_session_id=:sid AND id=:page
            """.trimIndent(), args)
            db.update("""
                UPDATE import_session SET updated_at=now(),version=version+1
                WHERE merchant_id=:merchant AND store_id=:store AND id=:sid
            """.trimIndent(), args)
        }
        return ImportPageState(resource, asset, hash, true)
    }

    @Transactional
    fun cancel(scope: MenuScope, client: UUID) {
        val session = findSession(scope, client, lock = true) ?: return
        if (session.canceled) return
        db.update("""
            UPDATE import_session SET canceled_at=now(),updated_at=now(),version=version+1
            WHERE merchant_id=:merchant AND store_id=:store AND id=:sid
        """.trimIndent(), scope.parameters + ("sid" to session.id))
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    fun image(scope: MenuScope, client: UUID, resource: UUID): Pair<String, org.springframework.core.io.Resource> {
        val session = requireSession(scope, client)
        if (session.canceled) missing()
        val page = pages(scope, session.id).firstOrNull { it.input.resourceId == resource } ?: missing()
        if (!page.state().uploaded) missing()
        return page.input.mimeType to objects.open(requireNotNull(page.objectKey))
    }

    private fun validate(page: ImportPageInput) {
        if (page.source !in setOf("camera", "gallery") || page.mimeType !in setOf("image/jpeg", "image/png") ||
            page.sizeBytes !in 1..26_214_400L || page.width !in 1..16384 || page.height !in 1..16384 ||
            page.width.toLong() * page.height > 48_000_000 || page.orientation !in 1..8 ||
            !page.sha256.matches(Regex("[a-f0-9]{64}"))) invalid("图片登记信息无效。")
    }

    private fun requireSession(scope: MenuScope, client: UUID, lock: Boolean = false) =
        findSession(scope, client, lock) ?: missing()

    private fun findSession(scope: MenuScope, client: UUID, lock: Boolean) = db.query("""
        SELECT id,canceled_at,menu_intent,target_menu_id,proposed_menu_name FROM import_session WHERE merchant_id=:merchant AND store_id=:store AND client_session_id=:client
    """.trimIndent() + if (lock) " FOR UPDATE" else "", scope.parameters + ("client" to client)) { rs, _ ->
        Session(rs.getObject("id", UUID::class.java), rs.getObject("canceled_at") != null,
            rs.getString("menu_intent")?.let { ImportIntent(it, rs.getObject("target_menu_id", UUID::class.java),
                rs.getString("proposed_menu_name")) })
    }.singleOrNull()

    private fun pages(scope: MenuScope, sid: UUID) = db.query("""
        SELECT p.*, a.object_key FROM import_page p
        LEFT JOIN source_asset a ON a.merchant_id=p.merchant_id AND a.store_id=p.store_id AND a.id=p.source_asset_id
        WHERE p.merchant_id=:merchant AND p.store_id=:store AND p.import_session_id=:sid ORDER BY p.page_no
    """.trimIndent(), scope.parameters + ("sid" to sid)) { rs, _ ->
        StoredImportPage(rs.getObject("id", UUID::class.java), rs.getInt("page_no"), ImportPageInput(
            rs.getObject("client_resource_id", UUID::class.java), rs.getString("source"), rs.getString("mime_type"),
            rs.getLong("size_bytes"), rs.getInt("width"), rs.getInt("height"), rs.getInt("orientation"), rs.getString("sha256"),
            rs.getObject("added_at", OffsetDateTime::class.java).toInstant(),
        ), rs.getObject("source_asset_id", UUID::class.java), rs.getString("object_key"))
    }

    private fun toState(client: UUID, session: Session, pages: List<StoredImportPage>): ImportSessionState {
        val states = pages.map { it.state() }
        val status = when {
            session.canceled -> "CANCELED"
            states.isNotEmpty() && states.all { it.uploaded } -> "UPLOADED"
            else -> "READY_TO_UPLOAD"
        }
        return ImportSessionState(client, status, states)
    }

    private fun StoredImportPage.state(): ImportPageState {
        val present = assetId != null && objectKey != null && objects.available(objectKey, input.sizeBytes)
        return ImportPageState(input.resourceId, assetId.takeIf { present }, input.sha256, present)
    }
}
