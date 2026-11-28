package com.menuapp.android.imageimport

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest
import java.util.UUID

internal fun importOriginal(store: ImportStore, session: String, source: String, replacement: String?, open: () -> InputStream?) {
    val staged = store.stageFile()
    try {
        val digest = MessageDigest.getInstance("SHA-256")
        var bytes = 0L
        (open() ?: throw ImportIssue("无法读取图片，请重新选择。")).use { stream ->
            staged.outputStream().use { output ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val count = stream.read(buffer)
                    if (count < 0) break
                    bytes += count
                    if (bytes > 25L * 1024 * 1024) throw ImportIssue("图片超过 25 MB，请重新选择。")
                    digest.update(buffer, 0, count)
                    output.write(buffer, 0, count)
                }
                output.flush()
                output.fd.sync()
            }
        }
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(staged.path, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) throw ImportIssue("图片损坏或无法读取。")
        if (bounds.outMimeType !in setOf("image/jpeg", "image/png")) throw ImportIssue("支持 JPEG 和 PNG，请选择其它图片。")
        if (bounds.outWidth > 16384 || bounds.outHeight > 16384 || bounds.outWidth.toLong() * bounds.outHeight > 48_000_000) {
            throw ImportIssue("图片像素尺寸过大，请重新选择。")
        }
        val exif = try {
            ExifInterface(staged.path).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1)
        } catch (_: IOException) {
            1
        }
        val orientation = exif.takeIf { it in 1..8 } ?: 1
        val warning = when {
            exif !in 0..8 -> "方向标记异常，请打开大图确认。"
            minOf(bounds.outWidth, bounds.outHeight) < 480 -> "分辨率偏低，建议补拍。"
            else -> null
        }
        val id = UUID.randomUUID().toString()
        val image = ImportImage(id, session, 0, source, bounds.outMimeType, bytes, bounds.outWidth, bounds.outHeight,
            orientation, digest.digest().joinToString("") { "%02x".format(it) }, System.currentTimeMillis(), warning)
        val check = previewBitmap(staged, image, 450) ?: throw ImportIssue("图片无法完整读取，请重新添加。")
        check.recycle()
        store.add(image, staged, replacement)
    } catch (_: IOException) {
        throw ImportIssue("图片读取或保存失败，请检查文件及存储空间。")
    } catch (_: SecurityException) {
        throw ImportIssue("图片访问授权已失效，请重新选择。")
    } finally {
        staged.delete()
    }
}

internal fun previewBitmap(file: File, image: ImportImage, maximum: Int): Bitmap? {
    val options = BitmapFactory.Options()
    while (maxOf(image.width, image.height) / (options.inSampleSize.coerceAtLeast(1)) > maximum * 2) {
        options.inSampleSize = options.inSampleSize.coerceAtLeast(1) * 2
    }
    val raw = BitmapFactory.decodeFile(file.path, options) ?: return null
    if (image.orientation == 1) return raw
    val matrix = Matrix().apply {
        when (image.orientation) {
            2 -> setScale(-1f, 1f)
            3 -> setRotate(180f)
            4 -> setScale(1f, -1f)
            5 -> { setRotate(90f); postScale(-1f, 1f) }
            6 -> setRotate(90f)
            7 -> { setRotate(270f); postScale(-1f, 1f) }
            8 -> setRotate(270f)
        }
    }
    return Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, matrix, true).also { if (it !== raw) raw.recycle() }
}
