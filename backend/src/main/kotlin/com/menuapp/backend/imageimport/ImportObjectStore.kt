package com.menuapp.backend.imageimport

import com.menuapp.backend.menu.MenuProblem
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.context.annotation.Profile
import org.springframework.core.env.Environment
import org.springframework.core.io.FileSystemResource
import org.springframework.core.io.Resource
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Component
import java.io.IOException
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.HexFormat
import javax.imageio.ImageIO

internal interface ImportObjectStore {
    fun available(key: String, size: Long): Boolean
    fun store(key: String, expected: ImportPageInput, stream: InputStream)
    fun open(key: String): Resource
    fun deleteRetainedImport(key: String)
}

@Component
@Profile("local-menu & !prod & !production")
@ConditionalOnProperty(name = ["menu.import.enabled"], havingValue = "true")
internal class LocalImportObjectStore(environment: Environment) : ImportObjectStore {
    private val root = Path.of(environment.getRequiredProperty("MENU_IMPORT_STORAGE_ROOT")).toAbsolutePath().normalize()

    override fun available(key: String, size: Long): Boolean = try {
        val path = resolve(key)
        Files.isRegularFile(path) && Files.size(path) == size
    } catch (_: IOException) {
        false
    }

    override fun store(key: String, expected: ImportPageInput, stream: InputStream) {
        val target = resolve(key)
        Files.createDirectories(target.parent)
        val staged = Files.createTempFile(target.parent, ".upload-", ".part")
        try {
            val digest = MessageDigest.getInstance("SHA-256")
            Files.newOutputStream(staged).use { output ->
                val buffer = ByteArray(64 * 1024)
                var total = 0L
                while (true) {
                    val count = stream.read(buffer)
                    if (count == -1) break
                    total += count
                    if (total > expected.sizeBytes) reject("图片长度与登记值不符。")
                    digest.update(buffer, 0, count)
                    output.write(buffer, 0, count)
                }
                if (total != expected.sizeBytes || HexFormat.of().formatHex(digest.digest()) != expected.sha256) {
                    reject("图片长度或校验值与登记值不符。")
                }
            }
            validateImage(staged, expected)
            Files.move(staged, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } finally {
            Files.deleteIfExists(staged)
        }
    }

    private fun validateImage(path: Path, expected: ImportPageInput) {
        try {
            ImageIO.createImageInputStream(path.toFile()).use { stream ->
                val readers = ImageIO.getImageReaders(stream)
                if (!readers.hasNext()) reject("图片格式不支持或文件损坏。")
                val reader = readers.next()
                try {
                    reader.input = stream
                    val mime = when (reader.formatName.lowercase()) {
                        "jpeg" -> "image/jpeg"
                        "png" -> "image/png"
                        else -> reject("图片格式不支持。")
                    }
                    if (mime != expected.mimeType || reader.getWidth(0) != expected.width || reader.getHeight(0) != expected.height) {
                        reject("图片格式或尺寸与登记值不符。")
                    }
                    var warning = false
                    reader.addIIOReadWarningListener { _, _ -> warning = true }
                    val stride = (maxOf(expected.width, expected.height) / 640).coerceAtLeast(1)
                    val settings = reader.defaultReadParam.apply { setSourceSubsampling(stride, stride, 0, 0) }
                    reader.read(0, settings).flush()
                    if (warning) reject("图片无法完整读取，请重新添加。")
                } finally {
                    reader.dispose()
                }
            }
        } catch (_: IOException) {
            reject("图片无法读取，请重新添加。")
        }
    }

    override fun open(key: String): Resource = FileSystemResource(resolve(key))

    override fun deleteRetainedImport(key: String) {
        val path = resolve(key)
        if (Files.exists(path) && !path.toRealPath().startsWith(root.toRealPath())) {
            throw IOException("Import image path is outside the storage root")
        }
        Files.deleteIfExists(path)
    }

    private fun resolve(key: String): Path = root.resolve(key).normalize().also { require(it.startsWith(root)) }

    private fun reject(message: String): Nothing = throw MenuProblem(HttpStatus.UNPROCESSABLE_ENTITY, "INVALID_IMAGE", message)
}
