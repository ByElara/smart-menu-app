package com.menuapp.android.menu

import java.io.*
import java.lang.reflect.Proxy
import java.util.zip.ZipFile
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test

class ReferenceExportTest {
    private val categories = listOf(ProductCategory("hot", "热菜"), ProductCategory("best", "招牌"))
    private val fixed = AdaptationItem(ProductDetail(
        ProductForm("rice", 1, "=米饭<&>🍚", price = "2"), "saved", false, false, "confirmed",
        categories = categories, defaultSkuId = "rice-id"))
    private val tea = fixed.copy(detail = fixed.detail.copy(form = ProductForm("tea", 1, "茶", mode = "variant",
        skus = listOf(SkuForm("s", "小杯", "杯", "0", priceStatus = "confirmed"),
            SkuForm("l", "大杯", "杯", "16", priceStatus = "confirmed"))),
        photos = listOf(ProductPhoto("b", 1), ProductPhoto("../a", 0)), defaultSkuId = "l"),
        targetCategory = "饮料").adjusted("1", false)
    private val combo = ComboForm("套餐", listOf(
        ComboPartForm("rice", productId = "rice", skuId = "rice-id", groupKey = "fixed"),
        ComboPartForm("tea", productId = "tea", skuId = "l", groupKey = "pick"),
        ComboPartForm("bad", productId = "tea", skuId = "unknown", groupKey = "pick")),
        listOf(ComboGroupForm("fixed", name = "主食"), ComboGroupForm("pick", name = "饮品", kind = "optional")))
    private val meal = fixed.copy(detail = fixed.detail.copy(form = ProductForm("meal", 2, "套餐", price = "23",
        sales = SalesForm(combo, listOf(OptionGroupForm(name = "口味", items = listOf(OptionForm(name = "辣"))),
            OptionGroupForm(name = "加料", items = listOf(OptionForm(name = "蛋", extra = "2")))))),
        photos = listOf(ProductPhoto("meal", 0, legacy = true)), defaultSkuId = "meal-id"))
    private val draft = fixed.copy(detail = fixed.detail.copy(form = ProductForm("draft", 1, "草稿", mode = "variant",
        skus = listOf(SkuForm("missing", "缺价"), SkuForm(name = "草稿", price = "9", draft = true),
            SkuForm("unknown", "待确认", price = "0", priceStatus = "pending"), SkuForm(name = "未确认"))),
        defaultSkuId = null))
    private fun session(items: List<AdaptationItem> = listOf(fixed, tea, meal, draft), menu: String = "A",
                        platform: String = "美团外卖") = AdaptationState(
        MenuSummary(7, emptyList(), items.map { ProductRow(it.id, it.detail.form.name, it.detail.categories,
            it.detail.form.mode, "saved", null, null, it.skus.size) }, menu, "合成菜单$menu"),
        platform, items, setOf("tea").intersect(items.map { it.id }.toSet()), checking = true)
    private val root = File(System.getProperty("a09.output") ?: "build/a09-current")
    private val cache = java.nio.file.Files.createTempDirectory("a09-").toFile()
    private val decode: (ByteArray) -> Boolean = JvmPhotos::decode
    private fun photo(id: String) = JvmPhotos.photo(id)
    private fun api(s: AdaptationState, change: Boolean = false, bytes: (String) -> ByteArray = ::photo): MenuRepository {
        var reads = 0
        return Proxy.newProxyInstance(javaClass.classLoader, arrayOf(MenuRepository::class.java)) { _, method, args ->
            when (method.name) {
                "overview" -> if (change && reads++ > 0) s.source.copy(version = 8) else s.source
                "detail" -> s.items.single { it.id == args[0] }.detail
                "photoBytes" -> {
                    val item = s.items.single { it.id == args[0] }
                    assertTrue(item.detail.photos.any { it.id == args[1] })
                    bytes(args[1] as String)
                }
                else -> error("Unexpected repository call: $method")
            }
        } as MenuRepository
    }

    @Test fun disabledVariantsHaveNoDefault() {
        val disabled = tea.copy(detail = tea.detail.copy(defaultSkuId = null,
            form = tea.detail.form.copy(skus = tea.skus.map { it.copy(active = false) })))
        assertTrue(tea.problems().isEmpty())
        assertTrue(ExportSnapshot(session(listOf(disabled))).reasons.getValue("tea").contains("缺少启用的默认 SKU"))
    }

    @Test fun incompleteMeasuredRemainsMeasured() = runBlocking {
        val item = fixed.copy(detail = fixed.detail.copy(measuredProduct = true))
        val s = session(listOf(item)).selectAll(setOf("rice"))
        val result = generateReferenceExport(cache, s, api(s), decode) {}
        assertTrue(result.pending.single().second.contains("计量规则不完整或未确认"))
        ZipFile(result.workbook).use { zip ->
            val xml = zip.getInputStream(zip.getEntry("xl/worksheets/sheet1.xml")).bufferedReader().use { it.readText() }
            assertTrue(xml.contains(">计量<"))
            assertFalse(xml.contains(">固定价<"))
        }
    }

    @Test fun threePlatforms() = runBlocking {
        val generations = mutableSetOf<String>()
        for ((slug, name) in mapOf("meituan" to "美团外卖", "taobao" to "淘宝闪购", "jd" to "京东秒送")) {
            val s = session(platform = name)
            val steps = mutableListOf<String>()
            val r = generateReferenceExport(cache, s, api(s), decode) { steps.add(it) }
            assertEquals(listOf(1, 1, 2, 3), listOf(r.selected, r.normal, r.pending.size, r.imageCount))
            assertTrue(steps.any { "3/3" in it })
            assertTrue(generations.add(r.generationId))
            val dir = File(root, "$slug/${r.generationId}").apply { mkdirs() }
            for (file in listOf(r.workbook, r.images)) {
                val copy = File(dir, file.name)
                assertTrue(saveReference(file) { copy.outputStream() }.startsWith("已保存"))
                assertEquals(file.inputStream().use { it.digest() }, copy.inputStream().use { it.digest() })
            }
            File(dir, "source.sha256").writeText(listOf("../a", "b", "meal").joinToString("\n") {
                photo(it).inputStream().digest()
            })
        }
    }

    @Test fun reorderAndRestore() {
        val reversed = tea.copy(detail = tea.detail.copy(form = tea.detail.form.copy(skus = tea.skus.reversed())))
        val item = ExportSnapshot(session(listOf(reversed))).exported.single()
        assertEquals(listOf("17.00", "1.00"), item.prices)
        assertEquals(listOf("16", "0"), item.restore().prices)
        assertEquals("0", tea.skus.first().price)
        assertEquals("rice-id", fixed.skus.single().id)
    }

    @Test fun frozenAndIsolated() {
        val categories = categories.toMutableList()
        val s = session(listOf(tea.copy(detail = tea.detail.copy(categories = categories))))
        val snapshot = ExportSnapshot(s)
        categories.clear()
        assertEquals(2, snapshot.exported.single().detail.categories.size)
        assertNotEquals(snapshot.adaptationSessionId, session(menu = "B").sessionId)
        assertTrue(s.canGenerate("A"))
        assertFalse(s.canGenerate("B"))
        assertFalse(s.copy(progress = "生成中").canGenerate("A"))
    }

    @Test fun emptyZipAndSaveRetry() = runBlocking {
        val s = session(listOf(fixed)).selectAll(setOf("rice"))
        val r = generateReferenceExport(cache, s, api(s), decode)
        assertEquals(0, ZipFile(r.images).use { it.size() })
        val ready = s.copy(export = r)
        assertFalse(ready.canGenerate("A"))
        assertNull(ready.beginSave("xlsx")!!.beginSave("zip"))
        assertTrue(saveReference(r.workbook, null).contains("取消"))
        assertTrue(saveReference(r.workbook) { throw IOException("ENOSPC") }.contains("失败"))
        assertTrue(saveReference(r.images) { ByteArrayOutputStream() }.contains("已保存"))
        assertTrue(saveReference(r.workbook) { ByteArrayOutputStream() }.contains("已保存"))
    }

    private fun fails(s: AdaptationState, repo: MenuRepository, cancel: Boolean = false) {
        val error = runCatching { runBlocking {
            generateReferenceExport(cache, s, repo, decode) {
                if (cancel && "1/3" in it) throw CancellationException("cancel")
            }
        } }.exceptionOrNull()
        if (cancel) assertTrue(error is CancellationException) else assertTrue("$error", error is MenuRequestException)
        assertTrue(cache.list()!!.isEmpty())
    }
    @Test fun sourceChanged() = fails(session(), api(session(), change = true))
    @Test fun interrupted() {
        val s = session()
        fails(s, object : MenuRepository by api(s) {
            override suspend fun photoBytes(product: String, photo: String): ByteArray {
                if (photo == "b") throw EOFException()
                return JvmPhotos.photo(photo)
            }
        })
    }

    @Test fun truncatedZipRejected() {
        val s = session()
        assertThrows(MenuRequestException::class.java) {
            runBlocking {
                generateReferenceExport(cache, s, api(s), decode) {
                    if ("读回" in it) {
                        val zip = cache.walk().single { file -> file.name.endsWith(".zip.part") }
                        RandomAccessFile(zip, "rw").use { out -> out.setLength(15) }
                    }
                }
            }
        }
        assertTrue(cache.list()!!.isEmpty())
    }

    @Test fun repeatedPhotoRejected() {
        val s = session(listOf(tea.copy(detail = tea.detail.copy(photos =
            listOf(ProductPhoto("a", 0), ProductPhoto("a", 1))))))
        fails(s, api(s))
    }

    @Test fun sameNameDraftPricesStaySeparate() {
        val a = SkuForm(name = "同名", draft = true)
        val b = a.copy()
        val item = draft.copy(detail = draft.detail.copy(form = draft.detail.form.copy(skus = listOf(a, b))))
            .priced(a.localKey, "4").priced(b.localKey, "5")
        assertEquals(listOf("4", "5"), ExportSnapshot(session(listOf(item))).exported.single().prices)
    }

    @Test fun menuMismatchBeforeWriting() {
        fails(session(), api(session(menu = "B")))
    }

    @Test fun midWriteOutOfSpace() = runBlocking {
        val s = session()
        val r = generateReferenceExport(cache, s, api(s), decode)
        val message = saveReference(r.workbook) {
            object : OutputStream() {
                override fun write(value: Int) { throw IOException("ENOSPC") }
            }
        }
        assertTrue(message.contains("失败"))
        assertTrue(r.workbook.isFile && r.images.isFile)
    }
    @Test fun invalidPngCrc() = fails(session(), api(session()) {
        photo(it).apply { this[30] = (this[30].toInt() xor 1).toByte() }
    })
    @Test fun damaged() = fails(session(), api(session()) { photo(it).copyOf(15) })
    @Test fun cancelled() = fails(session(), api(session()), true)
    @Test fun xlsxLimit() {
        val s = session(listOf(tea.copy(detail = tea.detail.copy(form = tea.detail.form.copy(description = "文".repeat(32768))))))
        fails(s, api(s))
    }
    @Test fun storageUnavailable() {
        val file = File(cache, "unavailable").apply { createNewFile() }
        assertThrows(MenuRequestException::class.java) {
            runBlocking { generateReferenceExport(file, session(), api(session()), decode) }
        }
    }
}
