package com.menuapp.android.imageimport

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import java.io.File
import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

internal enum class ImportStatus(val label: String) {
    DRAFT("草稿"), COLLECTING("采集中"), READY_TO_UPLOAD("等待上传"), UPLOADING("上传中"),
    PARTIAL_FAILED("部分图片上传失败"), UPLOAD_FAILED("上传失败"), UPLOADED("待 AI 识别"), CANCELED("已取消");

    val editable get() = this == DRAFT || this == COLLECTING
}

internal data class ImportIntent(val mode: String, val menuId: String? = null, val menuName: String? = null)
internal data class ImportSession(val id: String, val state: ImportStatus, val updated: Long, val queued: Boolean,
    val error: String?, val intent: ImportIntent?)
internal data class ImportImage(
    val id: String, val sessionId: String, val position: Int, val source: String, val mime: String,
    val size: Long, val width: Int, val height: Int, val orientation: Int, val sha256: String,
    val addedAt: Long, val warning: String?, val state: String = "PENDING", val assetId: String? = null,
    val error: String? = null,
)
internal data class ImageProgress(val sessionId: String, val imageId: String, val sent: Long, val size: Long)

internal class ImportStore private constructor(context: Context) :
    SQLiteOpenHelper(context, "menu-image-import.db", null, 2) {
    private val originals = File(context.noBackupFilesDir, "menu-originals").apply { check(isDirectory || mkdirs()) }
    val changes = MutableStateFlow(0L)
    val progress = MutableStateFlow<Map<String, ImageProgress>>(emptyMap())

    override fun onConfigure(db: SQLiteDatabase) = db.setForeignKeyConstraintsEnabled(true)

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("""CREATE TABLE session (id TEXT PRIMARY KEY, state TEXT NOT NULL, updated INTEGER NOT NULL,
            queued INTEGER NOT NULL DEFAULT 0, error TEXT, menu_intent TEXT, target_menu_id TEXT, proposed_menu_name TEXT)""")
        db.execSQL("""CREATE TABLE image (id TEXT PRIMARY KEY, session_id TEXT NOT NULL REFERENCES session(id),
            position INTEGER NOT NULL, source TEXT NOT NULL, mime TEXT NOT NULL, bytes INTEGER NOT NULL, width INTEGER NOT NULL,
            height INTEGER NOT NULL, orientation INTEGER NOT NULL, sha256 TEXT NOT NULL, added_at INTEGER NOT NULL,
            warning TEXT, state TEXT NOT NULL, asset_id TEXT, error TEXT, UNIQUE(session_id,sha256))""")
        db.execSQL("CREATE INDEX import_image_order ON image(session_id,position)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        check(oldVersion == 1 && newVersion == 2)
        db.execSQL("ALTER TABLE session ADD COLUMN menu_intent TEXT")
        db.execSQL("ALTER TABLE session ADD COLUMN target_menu_id TEXT")
        db.execSQL("ALTER TABLE session ADD COLUMN proposed_menu_name TEXT")
    }

    fun imageFile(id: String) = File(originals, "${UUID.fromString(id)}.original")
    fun stageFile() = File.createTempFile("copy-", ".part", originals)
    fun isAvailable(image: ImportImage): Boolean = imageFile(image.id).let { it.isFile && it.length() == image.size }

    fun sessions(): List<ImportSession> = readableDatabase.query("session", null, null, null, null, null, "updated DESC")
        .use { cursor -> buildList { while (cursor.moveToNext()) add(cursor.toSession()) } }

    fun session(id: String): ImportSession? = readableDatabase.query("session", null, "id=?", arrayOf(id), null, null, null)
        .use { if (it.moveToFirst()) it.toSession() else null }

    fun images(id: String): List<ImportImage> = readableDatabase.query("image", null, "session_id=?", arrayOf(id),
        null, null, "position").use { cursor -> buildList { while (cursor.moveToNext()) add(cursor.toImage()) } }

    @Synchronized
    fun create(intent: ImportIntent): String {
        val id = UUID.randomUUID().toString()
        writableDatabase.insertOrThrow("session", null, values("id" to id, "state" to ImportStatus.COLLECTING.name,
            "updated" to System.currentTimeMillis(), "menu_intent" to intent.mode,
            "target_menu_id" to intent.menuId, "proposed_menu_name" to intent.menuName))
        changed()
        return id
    }

    @Synchronized
    fun add(image: ImportImage, staged: File, replacement: String?) {
        val session = requireEditable(image.sessionId)
        val pages = images(session.id)
        val old = replacement?.let { id -> pages.firstOrNull { it.id == id } ?: throw ImportIssue("原图片已不存在。") }
        if (pages.any { it.sha256 == image.sha256 }) throw ImportIssue("已在本次导入中，未重复添加。")
        if (old == null && pages.size >= 30) throw ImportIssue("每次最多导入 30 张图片。")
        val target = imageFile(image.id)
        if (!staged.renameTo(target)) throw ImportIssue("无法保存图片，请检查设备存储空间。")
        try {
            transaction { db ->
                if (old != null) db.delete("image", "id=? AND session_id=?", arrayOf(old.id, session.id))
                db.insertOrThrow("image", null, values("id" to image.id, "session_id" to session.id,
                    "position" to (old?.position ?: ((pages.lastOrNull()?.position ?: 0) + 1)),
                    "source" to image.source, "mime" to image.mime, "bytes" to image.size,
                    "width" to image.width, "height" to image.height, "orientation" to image.orientation,
                    "sha256" to image.sha256, "added_at" to image.addedAt, "warning" to image.warning, "state" to "PENDING"))
                updateSession(db, session.id, ImportStatus.COLLECTING, false, null)
            }
        } catch (failure: Exception) {
            target.delete()
            throw failure
        }
        old?.let { imageFile(it.id).delete() }
        changed()
    }

    @Synchronized
    fun move(sessionId: String, id: String, offset: Int) {
        requireEditable(sessionId)
        val pages = images(sessionId)
        val index = pages.indexOfFirst { it.id == id }
        val neighbor = pages.getOrNull(index + offset) ?: return
        val page = pages.getOrNull(index) ?: return
        transaction { db ->
            db.update("image", values("position" to neighbor.position), "id=? AND session_id=?", arrayOf(page.id, sessionId))
            db.update("image", values("position" to page.position), "id=? AND session_id=?", arrayOf(neighbor.id, sessionId))
            updateSession(db, sessionId, ImportStatus.COLLECTING, false, null)
        }
        changed()
    }

    @Synchronized
    fun delete(sessionId: String, id: String) {
        requireEditable(sessionId)
        var removed = false
        transaction { db ->
            removed = db.delete("image", "id=? AND session_id=?", arrayOf(id, sessionId)) == 1
            updateSession(db, sessionId, ImportStatus.COLLECTING, false, null)
        }
        if (removed) imageFile(id).delete()
        changed()
    }

    @Synchronized
    fun cancel(sessionId: String) {
        val session = session(sessionId) ?: return
        if (session.state == ImportStatus.UPLOADING || session.state == ImportStatus.UPLOADED) return
        val pages = images(sessionId)
        transaction { db ->
            db.delete("image", "session_id=?", arrayOf(sessionId))
            updateSession(db, sessionId, ImportStatus.CANCELED, !session.state.editable, null)
        }
        pages.forEach { imageFile(it.id).delete() }
        changed()
    }

    @Synchronized
    fun setSession(id: String, state: ImportStatus, queued: Boolean, error: String? = null) {
        val session = session(id) ?: return
        if (session.state == ImportStatus.CANCELED && state != ImportStatus.CANCELED) return
        updateSession(writableDatabase, id, state, queued, error)
        changed()
    }

    @Synchronized
    fun claimUpload(id: String): Boolean {
        if (session(id)?.let { it.queued && it.state != ImportStatus.CANCELED } != true) return false
        updateSession(writableDatabase, id, ImportStatus.UPLOADING, true, null)
        changed()
        return true
    }

    @Synchronized
    fun markPage(session: String, page: String, state: String, asset: String? = null, error: String? = null) {
        writableDatabase.update("image", values("state" to state, "asset_id" to asset, "error" to error),
            "id=? AND session_id=?", arrayOf(page, session))
        changed()
    }

    @Synchronized
    fun cleanOrphans() {
        val cutoff = System.currentTimeMillis() - 86_400_000
        originals.listFiles()?.filter { it.lastModified() < cutoff }?.forEach { file ->
            val orphan = file.extension == "part" || (file.extension == "original" &&
                readableDatabase.rawQuery("SELECT 1 FROM image WHERE id=?", arrayOf(file.nameWithoutExtension)).use { !it.moveToFirst() })
            if (orphan) file.delete()
        }
    }

    private fun requireEditable(id: String): ImportSession = session(id)?.takeIf { it.state.editable }
        ?: throw ImportIssue("上传清单已提交，当前不能修改图片。")

    private fun updateSession(db: SQLiteDatabase, id: String, state: ImportStatus, queued: Boolean, error: String?) {
        db.update("session", values("state" to state.name, "queued" to if (queued) 1 else 0,
            "error" to error, "updated" to System.currentTimeMillis()), "id=?", arrayOf(id))
    }

    private inline fun transaction(write: (SQLiteDatabase) -> Unit) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            write(db)
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    private fun changed() = changes.update { it + 1 }

    private fun Cursor.optional(field: String): String? = getString(getColumnIndexOrThrow(field))
    private fun Cursor.value(field: String) = requireNotNull(optional(field))
    private fun Cursor.number(field: String) = getLong(getColumnIndexOrThrow(field))
    private fun Cursor.toSession() = ImportSession(value("id"), ImportStatus.valueOf(value("state")), number("updated"),
        number("queued") != 0L, optional("error"), optional("menu_intent")?.let {
            ImportIntent(it, optional("target_menu_id"), optional("proposed_menu_name"))
        })
    private fun Cursor.toImage() = ImportImage(value("id"), value("session_id"), number("position").toInt(), value("source"),
        value("mime"), number("bytes"), number("width").toInt(), number("height").toInt(), number("orientation").toInt(),
        value("sha256"), number("added_at"), optional("warning"), value("state"), optional("asset_id"), optional("error"))

    companion object {
        @Volatile private var instance: ImportStore? = null
        fun get(context: Context): ImportStore = instance ?: synchronized(this) {
            instance ?: ImportStore(context.applicationContext).also { instance = it }
        }

        private fun values(vararg entries: Pair<String, Any?>) = ContentValues().apply {
            entries.forEach { (key, value) ->
                when (value) {
                    null -> putNull(key)
                    is Int -> put(key, value)
                    is Long -> put(key, value)
                    is String -> put(key, value)
                    else -> error("Unsupported column value for $key")
                }
            }
        }
    }
}

internal class ImportIssue(message: String, val transient: Boolean = false) : Exception(message)
