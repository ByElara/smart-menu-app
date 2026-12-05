package com.menuapp.android.imageimport

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.menuapp.android.createImportApi
import java.io.File
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal enum class ImportPage(val title: String) {
    Import("导入菜单"), Photos("确认菜单图片"), Quality("图片质量检查"), Camera("拍摄菜单"),
    Progress("菜单导入任务"), History("最近识别任务"),
}

internal data class ImportUi(
    val page: ImportPage? = null, val sessions: List<ImportSession> = emptyList(), val session: ImportSession? = null,
    val images: List<ImportImage> = emptyList(), val working: Boolean = false, val message: String? = null,
    val replacement: String? = null, val openGallery: Boolean = false, val unavailableImages: Set<String> = emptySet(),
)

internal class ImportViewModel(private val app: Application) : AndroidViewModel(app) {
    private val store = ImportStore.get(app)
    private val api = createImportApi()
    private val mutable = MutableStateFlow(ImportUi())
    val ui = mutable.asStateFlow()
    val progress = store.progress
    val canUpload get() = api != null

    init {
        viewModelScope.launch {
            store.changes.collectLatest { refresh() }
        }
        viewModelScope.launch(Dispatchers.IO) {
            store.cleanOrphans()
            if (canUpload) store.sessions().filter { it.queued }.forEach { queueImport(app, it.id) }
        }
    }

    fun open(page: ImportPage?) = mutable.update { it.copy(page = page, message = null) }

    fun begin(gallery: Boolean = false, menuId: String? = null, menuName: String? = null) {
        execute {
            val intent = if (menuId == null) ImportIntent("NEW_MENU", menuName = menuName) else ImportIntent("APPEND", menuId)
            val id = withContext(Dispatchers.IO) { store.create(intent) }
            select(id, ImportPage.Import)
            if (gallery) mutable.update { it.copy(openGallery = true) }
        }
    }

    fun consumeGallery() = mutable.update { it.copy(openGallery = false) }

    fun reopen(id: String) {
        execute {
            val session = withContext(Dispatchers.IO) { store.session(id) } ?: return@execute
            select(id, if (session.state.editable) ImportPage.Photos else ImportPage.Progress)
            if (session.queued && canUpload) queueImport(app, id)
            if (!session.state.editable && session.state != ImportStatus.CANCELED && !session.queued && api != null) {
                withContext(Dispatchers.IO) {
                    val images = store.images(id)
                    val remote = api.status(id) ?: throw ImportIssue("服务端尚未核实该任务，请检查连接后重试。")
                    applyImportSnapshot(store, id, images, remote, resetPending = false)
                    if (remote.state == "UPLOADED") {
                        store.setSession(id, ImportStatus.UPLOADED, false)
                    } else if (session.state == ImportStatus.UPLOADED) {
                        val failed = if (remote.pages.any { it.uploaded }) ImportStatus.PARTIAL_FAILED else ImportStatus.UPLOAD_FAILED
                        store.setSession(id, failed, false, "有图片需要重新核实或上传。")
                    }
                }
            }
        }
    }

    fun openCamera(replacement: String? = null) =
        mutable.update { it.copy(page = ImportPage.Camera, message = null, replacement = replacement) }

    fun cameraFile(): File = File.createTempFile("menu-camera-", ".jpg", app.cacheDir)

    fun addCamera(file: File, sessionId: String, replacement: String?) {
        val current = ui.value
        if (current.page != ImportPage.Camera || current.session?.id != sessionId || current.replacement != replacement ||
            current.working) {
            file.delete()
            return
        }
        execute {
            try {
                withContext(Dispatchers.IO) { importOriginal(store, sessionId, "camera", replacement, file::inputStream) }
                open(ImportPage.Photos)
            } finally {
                file.delete()
            }
        }
    }

    fun addGallery(uris: List<Uri>) {
        val session = ui.value.session ?: return
        if (uris.isEmpty()) return
        execute {
            val notices = withContext(Dispatchers.IO) {
                uris.mapNotNull { uri ->
                    try {
                        importOriginal(store, session.id, "gallery", null) { app.contentResolver.openInputStream(uri) }
                        null
                    } catch (issue: ImportIssue) {
                        issue.message
                    }
                }.distinct()
            }
            open(ImportPage.Photos)
            mutable.update { it.copy(message = notices.joinToString(" ").ifBlank { null }) }
        }
    }

    fun move(id: String, offset: Int) = change { store.move(it, id, offset) }
    fun delete(id: String) = change { store.delete(it, id) }

    fun saveDraft() = change {
        if (store.session(it)?.state?.editable == true) store.setSession(it, ImportStatus.DRAFT, false)
        mutable.update { state -> state.copy(page = null, message = null) }
    }

    fun cancel() = change {
        store.cancel(it)
        if (store.session(it)?.queued == true && canUpload) queueImport(app, it)
        mutable.update { state -> state.copy(page = ImportPage.History) }
    }

    fun upload() = change { id ->
        if (!canUpload) throw ImportIssue("当前构建未连接导入服务。")
        val session = store.session(id) ?: return@change
        if (session.state == ImportStatus.UPLOADED || session.state == ImportStatus.CANCELED ||
            session.state == ImportStatus.UPLOADING) return@change
        if (store.images(id).isEmpty()) throw ImportIssue("请先添加菜单图片。")
        store.setSession(id, ImportStatus.READY_TO_UPLOAD, true)
        queueImport(app, id)
        mutable.update { it.copy(page = ImportPage.Progress) }
    }

    suspend fun taskImages(session: String) = withContext(Dispatchers.IO) { store.images(session) }

    fun file(id: String) = store.imageFile(id)

    private fun change(action: (String) -> Unit) {
        val session = ui.value.session ?: return
        execute { withContext(Dispatchers.IO) { action(session.id) } }
    }

    private fun execute(block: suspend () -> Unit) {
        if (ui.value.working) return
        mutable.update { it.copy(working = true, message = null) }
        viewModelScope.launch {
            try {
                block()
            } catch (issue: ImportIssue) {
                mutable.update { it.copy(message = issue.message) }
            } catch (_: IOException) {
                mutable.update { it.copy(message = "无法读取或保存图片，请检查设备存储。") }
            } catch (_: android.database.sqlite.SQLiteException) {
                mutable.update { it.copy(message = "导入草稿保存失败，请检查设备存储。") }
            } finally {
                refresh()
                mutable.update { it.copy(working = false) }
            }
        }
    }

    private suspend fun select(id: String, page: ImportPage) {
        val (session, images, missing) = withContext(Dispatchers.IO) {
            val images = store.images(id)
            Triple(store.session(id), images, unavailable(images))
        }
        mutable.update { it.copy(session = session, page = page, images = images, unavailableImages = missing) }
    }

    private suspend fun refresh() {
        val id = ui.value.session?.id
        val (sessions, images, missing) = withContext(Dispatchers.IO) {
            val images = id?.let(store::images).orEmpty()
            Triple(store.sessions(), images, unavailable(images))
        }
        mutable.update {
            if (it.session?.id != id) it.copy(sessions = sessions)
            else it.copy(sessions = sessions, session = sessions.firstOrNull { session -> session.id == id }, images = images,
                unavailableImages = missing)
        }
    }

    private fun unavailable(images: List<ImportImage>): Set<String> =
        images.filterNot(store::isAvailable).mapTo(mutableSetOf()) { it.id }
}
