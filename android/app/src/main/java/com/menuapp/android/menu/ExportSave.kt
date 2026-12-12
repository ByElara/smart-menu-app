package com.menuapp.android.menu

import java.io.File
import java.io.IOException
import java.io.OutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext

internal fun AdaptationState.beginSave(kind: String): AdaptationState? =
    if (export == null || saving != null || kind !in listOf("xlsx", "zip")) null
    else copy(saving = kind, notice = null)

internal suspend fun saveReference(file: File, open: (() -> OutputStream?)?): String =
    withContext(Dispatchers.IO) {
        if (open == null) return@withContext "已取消保存，可重新选择位置。"
        try {
            file.inputStream().use { input ->
                val output = open() ?: throw IOException("Provider unavailable")
                output.use {
                    val buffer = ByteArray(32768)
                    var count = 0L
                    while (true) {
                        coroutineContext.ensureActive()
                        val size = input.read(buffer)
                        if (size < 0) break
                        it.write(buffer, 0, size)
                        count += size
                    }
                    if (count == 0L || count != file.length()) throw IOException("Incomplete copy")
                    it.flush()
                }
            }
            "已保存 ${file.name}"
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Exception) {
            "保存失败，请检查位置和可用空间后重试。"
        }
    }
