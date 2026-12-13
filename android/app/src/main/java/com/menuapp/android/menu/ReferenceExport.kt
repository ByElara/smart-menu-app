package com.menuapp.android.menu

import java.io.File
import java.io.IOException
import java.math.BigDecimal
import java.util.UUID
import java.util.zip.ZipFile
import java.util.zip.ZipEntry
import java.security.MessageDigest
import java.io.InputStream
import android.graphics.BitmapFactory
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext

internal data class ReferenceExportResult(
    val generationId: String,
    val workbook: File,
    val images: File,
    val selected: Int,
    val normal: Int,
    val pending: List<Pair<String, List<String>>>,
    val imageCount: Int,
)

internal suspend fun generateReferenceExport(
    directory: File,
    session: AdaptationState,
    api: MenuRepository,
    decode: (ByteArray) -> Boolean = ::decodeImage,
    progress: (String) -> Unit = {},
): ReferenceExportResult = withContext(Dispatchers.IO) {
    val snapshot = ExportSnapshot(session)
    val exported = snapshot.exported
    val included = snapshot.included
    val reasons = snapshot.reasons
    val itemsById = included.associateBy { it.id }

    suspend fun verifySource() {
        if (api.overview() != snapshot.source) {
            throw MenuRequestException("中央菜单已变化，请退出后重新适配。")
        }
        included.forEach { item ->
            val current = api.detail(item.id)
            if (current != item.detail) {
                throw MenuRequestException("中央商品资料或图片已变化，请退出后重新适配。")
            }
        }
    }

    progress("核对中央菜单")
    verifySource()
    val folder = File(directory, snapshot.generationId)
    val workbook = File(folder, "平台适配参考表.xlsx.part")
    val images = File(folder, "商品图片.zip.part")
    if (!folder.mkdirs()) throw MenuRequestException("缓存不可用，请检查存储空间后重试。")
    var complete = false
    try {
        val hashes = linkedMapOf<String, String>()
        val count = exported.sumOf { it.detail.photos.size }
        progress("生成图片 ZIP · 0/$count")
        val photoRows = mutableListOf<List<Any?>>()
        ZipOutputStream(images.outputStream().buffered()).use { zip ->
            exported.forEach { item ->
                if (item.detail.photos.distinctBy { it.position }.size != item.detail.photos.size)
                    throw MenuRequestException("商品图片顺序重复，请核对后重试。")
                item.detail.photos.sortedBy { it.position }.forEachIndexed { index, photo ->
                    coroutineContext.ensureActive()
                    val bytes = try {
                        api.photoBytes(item.id, photo.id)
                    } catch (_: IOException) {
                        throw MenuRequestException("读取商品图片中断，请检查连接后重试。")
                    }
                    val imageKey = key("I", item.id, photo.id)
                    val ext = imageExtension(bytes)
                    val mime = if (ext == "jpg") "image/jpeg" else "image/png"
                    if ((photo.contentType != null && photo.contentType != mime) || !decode(bytes))
                        throw MenuRequestException("商品图片损坏或格式不符，请核对后重试。")
                    val path = "images/${productKey(item.id)}/$imageKey.$ext"
                    if (path in hashes) throw MenuRequestException("商品图片重复，请核对后重试。")
                    zip.putNextEntry(ZipEntry(path))
                    zip.write(bytes)
                    zip.closeEntry()
                    hashes[path] = bytes.inputStream().digest()
                    progress("生成图片 ZIP · ${hashes.size}/$count")
                    photoRows.add(listOf(productKey(item.id), imageKey, if (index == 0) "主图" else "附图", index + 1, path, hashes[path], if (photo.legacy) "旧商品图" else "商品图"))
                }
            }
        }
        fun status(item: AdaptationItem) = when {
            item.id !in reasons -> "依赖引用"
            reasons.getValue(item.id).isNotEmpty() -> "待处理"
            else -> "符合本系统条件"
        }

        progress("生成七表 XLSX")
        val sheets = listOf(
            ReferenceSheet("商品信息", listOf("商品键", "名称", "描述", "原料", "分量", "类型", "导出状态",
                "图片状态"), included.map { item ->
                val form = item.detail.form
                val type = when {
                    form.sales.combo != null -> "套餐"
                    item.detail.measuredProduct || form.measured.quantity.isNotBlank() -> "计量"
                    else -> saleMode(form.mode)
                }
                listOf(productKey(item.id), form.name, form.description, form.ingredients, form.productPortion,
                    type, status(item), when {
                        item.id !in reasons -> "依赖引用"
                        item.detail.photos.isEmpty() -> "无中央商品图片"
                        else -> "已列入图片索引"
                    })
            }),
            ReferenceSheet("SKU规格", listOf("商品键", "SKU键", "名称", "默认", "单位", "中央参考价（元）",
                "本次售价（元）", "状态", "启用"), included.flatMap { item ->
                val defaultId = item.detail.defaultSkuId
                item.skus.mapIndexed { i, sku ->
                    val default = defaultId != null && sku.id == defaultId
                    val state = when {
                        sku.draft -> "草稿 SKU"
                        sku.id.isNullOrBlank() -> "SKU 未确认"
                        sku.price.isBlank() -> "缺价"
                        sku.priceStatus != "confirmed" -> "价格待确认"
                        money(sku.price)?.signum() == 0 -> "已确认零元"
                        else -> "已确认"
                    }
                    listOf(productKey(item.id), skuKey(item, i), sku.name, yesNo(default), sku.unit,
                        money(sku.price), if (item.id in reasons) money(item.priceBySku.getValue(item.binding(sku))) else null,
                        "$state · ${status(item)}", yesNo(sku.active))
                }
            }),
            ReferenceSheet("套餐组成", listOf("套餐键", "组键", "组名", "组类型", "最少", "最多", "子商品键",
                "子SKU键", "子品名称", "子规格", "数量", "默认", "加价（元）", "子项键", "替换项键", "可用", "引用状态"),
                exported.flatMap { comboRows(it, itemsById) }),
            ReferenceSheet("口味与加料", listOf("商品键", "组键", "组名", "必选", "最少", "最多", "选项键",
                "选项名", "默认", "加价（元）", "启用"), exported.flatMap { item ->
                item.detail.form.sales.options.flatMapIndexed { i, group ->
                    val groupKey = key("G", item.id, group.id ?: "选项-$i")
                    val groupRow = listOf(productKey(item.id), groupKey, group.name, yesNo(group.required),
                        group.min.toIntOrNull(), group.max.toIntOrNull())
                    if (group.items.isEmpty()) listOf(groupRow) else group.items.mapIndexed { j, option ->
                        groupRow + listOf(key("O", groupKey, option.id ?: j.toString()), option.name,
                            yesNo(option.defaultSelected), money(option.extra), yesNo(option.active))
                    }
                }
            }),
            ReferenceSheet("商品分类", listOf("商品键", "中央分类键", "中央分类", "临时目标分类", "映射证据状态"),
                included.flatMap { item ->
                    val target = item.targetCategory.takeIf { item.id in reasons && it.isNotBlank() }
                    val evidence = if (target == null) "目标分类待核实" else "本次手填，平台待核实"
                    val categories = item.detail.categories
                    if (categories.isEmpty()) listOf(listOf(productKey(item.id), null, "未分类", target, evidence))
                    else categories.distinctBy { it.id }.map { category ->
                        listOf(productKey(item.id), key("C", category.id), category.name, target, evidence)
                    }
                }),
            ReferenceSheet("图片索引", listOf("商品键", "图片键", "主/附图", "顺序", "ZIP 相对路径", "SHA-256", "来源"), photoRows),
            ReferenceSheet("待处理清单", listOf("商品键", "商品名", "原因/缺失字段", "详细原因", "修复建议"),
                exported.flatMap { item ->
                    reasons.getValue(item.id).map { reason ->
                        val structure = "平台表达" in reason
                        listOf(productKey(item.id), item.detail.form.name, if (structure) "销售结构待核实" else reason,
                            reason, when {
                                structure -> "保留现有结构，按目标平台实际能力人工核对"
                                "售价" in reason || "金额" in reason -> "核对本次售价，必要时先补充中央参考价"
                                else -> "在中央菜单补全商品资料后重新适配"
                            })
                    }
                }),
        )
        writeReferenceWorkbook(workbook, "参考资料（非官方模板） · ${snapshot.platform} · ${snapshot.sourceSummary}", sheets)
        progress("读回校验 XLSX 和 ZIP")
        verifyWorkbook(workbook, sheets)
        ZipFile(images).use { zip ->
            if (zip.size() != hashes.size) throw IOException("ZIP count")
            hashes.forEach { (name, hash) ->
                coroutineContext.ensureActive()
                val entry = zip.getEntry(name) ?: throw IOException("ZIP entry")
                if (zip.getInputStream(entry).use { it.digest() } != hash) throw IOException("ZIP digest")
            }
        }
        verifySource()
        coroutineContext.ensureActive()
        fun publish(part: File): File {
            val target = File(folder, part.name.removeSuffix(".part"))
            if (!part.renameTo(target)) throw IOException("Cannot publish")
            return target
        }
        val pending = exported.filter { reasons.getValue(it.id).isNotEmpty() }
            .map { it.detail.form.name to reasons.getValue(it.id) }
        ReferenceExportResult(snapshot.generationId, publish(workbook), publish(images), snapshot.selected.size,
            exported.size - pending.size, pending, photoRows.size).also { complete = true }
    } catch (_: IOException) {
        throw MenuRequestException("无法生成参考文件，请检查可用存储后重试。")
    } finally {
        if (!complete) folder.deleteRecursively()
    }
}

private fun comboRows(item: AdaptationItem, items: Map<String, AdaptationItem>): List<List<Any?>> {
    val combo = item.detail.form.sales.combo ?: return emptyList()
    val groups = combo.groups.associateBy { it.key }
    val parts = combo.items.mapIndexed { i, part ->
        val group = groups[part.groupKey]
        val replacement = part.replacesKey?.let { id -> combo.items.firstOrNull { it.key == id || it.id == id } }
        val child = items[part.productId]
        val skuIndex = child?.let { component ->
            if (part.skuId == null && component.skus.size == 1) 0
            else if (part.skuId != null) component.skus.indexOfFirst { it.id == part.skuId } else -1
        } ?: -1
        val sku = child?.skus?.getOrNull(skuIndex)
        val reference = when {
            child == null -> "子商品不可解析"
            sku == null || sku.id == null || sku.draft -> "子SKU不可解析"
            child.id == item.id -> "自引用待核对"
            part.groupKey != null && group == null -> "组不可解析"
            part.replacesKey != null && replacement == null -> "替换项不可解析"
            else -> "引用已保留，平台表达待核实"
        }
        listOf(productKey(item.id), group?.let { key("G", item.id, it.key) }, group?.name,
            group?.kind, group?.min?.toIntOrNull(), group?.max?.toIntOrNull(),
            child?.let { productKey(it.id) }, if (child != null && sku?.id != null && !sku.draft) skuKey(child, skuIndex) else null,
            part.productName.ifBlank { child?.detail?.form?.name.orEmpty() }, part.skuName.ifBlank { sku?.name.orEmpty() },
            part.quantity.toBigDecimalOrNull(), yesNo(part.defaultSelected), money(part.extra),
            key("B", item.id, part.id ?: part.key.ifBlank { i.toString() }),
            replacement?.let { key("B", item.id, it.id ?: it.key) }, yesNo(part.available), reference)
    }
    return parts + combo.groups.filter { group -> combo.items.none { it.groupKey == group.key } }.map { group ->
        listOf(productKey(item.id), key("G", item.id, group.key), group.name, group.kind,
            group.min.toIntOrNull(), group.max.toIntOrNull())
    }
}

private fun key(prefix: String, vararg identity: String): String =
    "$prefix-${UUID.nameUUIDFromBytes(identity.joinToString("\u0000").toByteArray(Charsets.UTF_8))}"

private fun productKey(id: String) = key("P", id)
private fun skuKey(item: AdaptationItem, index: Int) = key("S", item.id, item.binding(item.skus[index]))
private fun yesNo(value: Boolean) = if (value) "是" else "否"
private fun money(value: String): BigDecimal? = try {
    minorPrice(value)?.let { BigDecimal.valueOf(it, 2) }
} catch (_: MenuRequestException) {
    null
}

private fun imageExtension(bytes: ByteArray): String = when {
    bytes.size >= 4 && bytes[0] == 0xff.toByte() && bytes[1] == 0xd8.toByte() && bytes[bytes.size-2] == 0xff.toByte() && bytes.last() == 0xd9.toByte() -> "jpg"
    validPng(bytes) -> "png"
    else -> throw MenuRequestException("中央商品图片格式异常，请核对图片后重试。")
}

// Some decoders tolerate a damaged chunk. Verify each CRC before decoding.
private fun validPng(bytes: ByteArray): Boolean {
    val input = java.nio.ByteBuffer.wrap(bytes)
    if (bytes.size < 33 || !bytes.copyOf(8).contentEquals(byteArrayOf(0x89.toByte(), 80, 78, 71, 13, 10, 26, 10))) return false
    input.position(8)
    val crc = java.util.zip.CRC32()
    while (input.remaining() >= 12) {
        val length = input.int
        if (length < 0 || length > input.remaining() - 8) return false
        crc.reset()
        crc.update(bytes, input.position(), length + 4)
        val type = input.int
        input.position(input.position() + length)
        if (input.int != crc.value.toInt()) return false
        if (type == 0x49454e44) return length == 0 && !input.hasRemaining() // IEND
    }
    return false
}

private fun decodeImage(bytes: ByteArray): Boolean {
    val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
    if (options.outWidth <= 0 || options.outHeight <= 0) return false
    options.inJustDecodeBounds = false
    while (maxOf(options.outWidth, options.outHeight) / options.inSampleSize.coerceAtLeast(1) > 2048)
        options.inSampleSize = options.inSampleSize.coerceAtLeast(1) * 2
    val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options) ?: return false
    bitmap.recycle()
    return true
}

internal fun InputStream.digest(): String {
    val digest = MessageDigest.getInstance("SHA-256")
    val buffer = ByteArray(32768)
    while (true) {
        val n = read(buffer)
        if (n < 0) break
        digest.update(buffer, 0, n)
    }
    return digest.digest().joinToString("") { "%02x".format(it) }
}
