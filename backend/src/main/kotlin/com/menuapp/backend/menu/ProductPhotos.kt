package com.menuapp.backend.menu

import com.fasterxml.jackson.databind.JsonNode
import com.menuapp.backend.imageimport.ImportObjectStore
import org.springframework.beans.factory.ObjectProvider
import jakarta.servlet.http.HttpServletRequest
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.context.annotation.Profile
import org.springframework.http.CacheControl
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import org.springframework.web.bind.annotation.*
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest
import java.util.HexFormat
import java.util.UUID
import javax.imageio.ImageIO

data class PhotoOrder(val ids: List<UUID>)

@RestController
@RequestMapping("/api/v1/menu/products/{product}/photos")
@Profile("local-menu & !prod & !production")
@ConditionalOnProperty(name = ["menu.database.enabled"], havingValue = "true")
internal class ProductPhotoController(private val photos: ProductPhotos, private val access: DevMenuAccess) {
    @GetMapping
    fun list(request: HttpServletRequest, @PathVariable product: UUID) =
        mapOf("photos" to photos.list(access.scope(request), product))

    @PostMapping(consumes = ["image/jpeg", "image/png"])
    fun add(request: HttpServletRequest, @PathVariable product: UUID) =
        mapOf("photos" to photos.add(access.scope(request, write = true), product,
            MediaType.parseMediaType(request.contentType).let { "${it.type}/${it.subtype}" }, request.inputStream))

    @PutMapping
    fun reorder(request: HttpServletRequest, @PathVariable product: UUID, @RequestBody order: PhotoOrder) =
        mapOf("photos" to photos.reorder(access.scope(request, write = true), product, order.ids))

    @DeleteMapping("/{photo}")
    fun remove(request: HttpServletRequest, @PathVariable product: UUID, @PathVariable photo: UUID) =
        mapOf("photos" to photos.remove(access.scope(request, write = true), product, photo))

    @GetMapping("/{photo}")
    fun bytes(request: HttpServletRequest, @PathVariable product: UUID, @PathVariable photo: UUID): ResponseEntity<ByteArray> {
        val (type, data) = photos.bytes(access.scope(request), product, photo)
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).contentType(MediaType.parseMediaType(type)).body(data)
    }
}

@Service
@ConditionalOnProperty(name = ["menu.database.enabled"], havingValue = "true")
internal class ProductPhotos(private val repo: MenuRepository, private val objects: ObjectProvider<ImportObjectStore>) {
    fun list(scope: MenuScope, product: UUID): List<JsonNode> {
        repo.product(scope, product)
        return repo.photos(scope, product)
    }

    @Transactional
    fun add(scope: MenuScope, product: UUID, type: String, stream: InputStream): List<JsonNode> {
        val data = stream.readNBytes(MAX_BYTES + 1)
        if (data.isEmpty() || data.size > MAX_BYTES) invalid("商品图片最多 4 MB。")
        validate(data, type)
        val sha = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(data))
        val current = forWrite(scope, product)
        val args = scope.parameters + mapOf("product" to product, "sha" to sha)
        val exists = repo.db.queryForObject("""
            SELECT EXISTS (SELECT FROM product_photo WHERE ${MenuRepository.menuFilter} AND product_id=:product AND sha256=:sha)
        """.trimIndent(), args, Boolean::class.java) == true
        if (exists) return current
        if (current.size >= MAX_PHOTOS) invalid("每道菜最多上传 8 张图片。")
        val position = (current.lastOrNull()?.path("position")?.asInt() ?: -1) + 1
        repo.db.update("""
            INSERT INTO product_photo(id,merchant_id,store_id,menu_id,product_id,position,content_type,sha256,content)
            VALUES (:id,:merchant,:store,:menu,:product,:position,:type,:sha,:content)
        """.trimIndent(), args + mapOf("id" to UUID.randomUUID(), "position" to position, "type" to type, "content" to data))
        return repo.photos(scope, product)
    }

    @Transactional
    fun reorder(scope: MenuScope, product: UUID, ids: List<UUID>): List<JsonNode> {
        val current = forWrite(scope, product)
        if (ids.size != current.size || ids.toSet() != current.map { UUID.fromString(it.path("id").asText()) }.toSet()) {
            conflict("PHOTO_ORDER_CHANGED", "商品图片已变化，请刷新后调整顺序。")
        }
        ids.forEachIndexed { position, id ->
            repo.db.update("""
                UPDATE product_photo SET position=:position
                WHERE ${MenuRepository.menuFilter} AND product_id=:product AND id=:id
            """.trimIndent(), scope.parameters + mapOf("position" to position, "product" to product, "id" to id))
        }
        return repo.photos(scope, product)
    }

    @Transactional
    fun remove(scope: MenuScope, product: UUID, id: UUID): List<JsonNode> {
        forWrite(scope, product)
        repo.db.update("DELETE FROM product_photo WHERE ${MenuRepository.menuFilter} AND product_id=:product AND id=:id",
            scope.parameters + mapOf("product" to product, "id" to id))
        return repo.photos(scope, product)
    }

    fun bytes(scope: MenuScope, product: UUID, id: UUID): Pair<String, ByteArray> = repo.db.query("""
        SELECT content_type,content FROM product_photo WHERE ${MenuRepository.menuFilter} AND product_id=:product AND id=:id
    """.trimIndent(), scope.parameters + mapOf("product" to product, "id" to id)) { rs, _ ->
        rs.getString("content_type") to rs.getBytes("content")
    }.singleOrNull() ?: (if (id == product) legacy(scope, product) else null) ?: missing()

    private fun legacy(scope: MenuScope, product: UUID): Pair<String, ByteArray>? {
        val key = repo.legacyPhotoKey(scope, product) ?: return null
        val objectStore = objects.ifAvailable ?: return null
        return try {
            val resource = objectStore.open(key)
            if (!resource.exists()) return null
            val bytes = resource.inputStream.use { it.readNBytes(MAX_BYTES + 1) }
            if (bytes.size !in 4..MAX_BYTES) return null
            val type = if (bytes[0] == 0xff.toByte() && bytes[1] == 0xd8.toByte()) "image/jpeg" else "image/png"
            validate(bytes, type)
            type to bytes
        } catch (_: IOException) {
            null
        } catch (_: MenuProblem) {
            null
        }
    }

    private fun forWrite(scope: MenuScope, product: UUID): List<JsonNode> {
        repo.menu(scope, lock = true)
        val row = repo.product(scope, product)
        if (row.path("state").asText() == "archived") invalid("该菜品已归档。")
        val current = repo.photos(scope, product)
        if (current.singleOrNull()?.path("legacy")?.asBoolean() != true) return current
        val args = scope.parameters + ("product" to product)
        legacy(scope, product)?.let { (type, bytes) ->
            val sha = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes))
            repo.db.update("""
                INSERT INTO product_photo(id,merchant_id,store_id,menu_id,product_id,position,content_type,sha256,content)
                VALUES (:product,:merchant,:store,:menu,:product,0,:type,:sha,:bytes)
            """.trimIndent(), args + mapOf("type" to type, "sha" to sha, "bytes" to bytes))
            repo.db.update("UPDATE product SET image_asset_id=NULL WHERE ${MenuRepository.menuFilter} AND id=:product", args)
        }
        return repo.photos(scope, product).filterNot { it.path("legacy").asBoolean() }
    }

    private fun validate(bytes: ByteArray, type: String) {
        try {
            ImageIO.createImageInputStream(bytes.inputStream()).use { input ->
                val readers = ImageIO.getImageReaders(input)
                if (!readers.hasNext()) invalid("请选择可读取的 JPG 或 PNG 图片。")
                val reader = readers.next()
                try {
                    reader.input = input
                    val detected = when (reader.formatName.lowercase()) {
                        "jpeg" -> "image/jpeg"
                        "png" -> "image/png"
                        else -> ""
                    }
                    val width = reader.getWidth(0)
                    val height = reader.getHeight(0)
                    if (detected != type || width <= 0 || height <= 0 || width.toLong() * height > 24_000_000L) {
                        invalid("商品图片格式或尺寸不受支持。")
                    }
                    var warning = false
                    reader.addIIOReadWarningListener { _, _ -> warning = true }
                    val stride = (maxOf(width, height) / 640).coerceAtLeast(1)
                    val settings = reader.defaultReadParam.apply { setSourceSubsampling(stride, stride, 0, 0) }
                    reader.read(0, settings).flush()
                    if (warning) invalid("商品图片无法完整读取。")
                } finally {
                    reader.dispose()
                }
            }
        } catch (_: IOException) {
            invalid("商品图片无法读取。")
        }
    }

    private companion object {
        const val MAX_BYTES = 4 * 1024 * 1024
        const val MAX_PHOTOS = 8
    }
}
