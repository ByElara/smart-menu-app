package com.menuapp.backend.imageimport

import java.time.Instant
import java.util.UUID

data class ImportManifest(val pages: List<ImportPageInput>, val intent: ImportIntent? = null)
data class ImportIntent(val mode: String, val menuId: UUID? = null, val menuName: String? = null)

data class ImportPageInput(
    val resourceId: UUID, val source: String, val mimeType: String, val sizeBytes: Long,
    val width: Int, val height: Int, val orientation: Int, val sha256: String, val addedAt: Instant,
)

internal data class StoredImportPage(
    val id: UUID, val pageNo: Int, val input: ImportPageInput,
    val assetId: UUID?, val objectKey: String?,
)

internal data class ImportPageState(
    val resourceId: UUID, val assetId: UUID?, val sha256: String, val uploaded: Boolean,
)

internal data class ImportSessionState(val sessionId: UUID, val status: String, val pages: List<ImportPageState>)
