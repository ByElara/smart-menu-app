package com.menuapp.android.menu

import java.io.File
import java.math.BigDecimal
import java.util.zip.ZipFile
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class WorkbookCompatibilityTest {
    @get:Rule val temp = TemporaryFolder()

    private val names = listOf("商品信息", "SKU规格", "套餐组成", "口味与加料", "商品分类", "图片索引", "待处理清单")
    private val sheets = names.mapIndexed { i, name ->
        ReferenceSheet(name, listOf("名称", "缺价", "零元"),
            if (i == 0) listOf(listOf("=茶&饭", null, BigDecimal("0.00"))) else emptyList())
    }

    private fun book(): File = temp.newFile("test.xlsx").also {
        writeReferenceWorkbook(it, "参考文件", sheets)
        verifyWorkbook(it, sheets)
    }

    private fun ZipFile.xml(path: String) = getInputStream(getEntry(path)).use {
        DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }.newDocumentBuilder().parse(it)
    }

    @Test fun stylePartIsRegisteredOnce() {
        ZipFile(book()).use { z ->
            val types = z.xml("[Content_Types].xml").getElementsByTagName("Override")
            val style = (0 until types.length).map { types.item(it).attributes }
                .single { it.getNamedItem("PartName").nodeValue == "/xl/styles.xml" }
            assertEquals("application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml",
                style.getNamedItem("ContentType").nodeValue)
            val rels = z.xml("xl/_rels/workbook.xml.rels").getElementsByTagName("Relationship")
            val attrs = (0 until rels.length).map { rels.item(it).attributes }
            assertEquals(8, attrs.map { it.getNamedItem("Id").nodeValue }.distinct().size)
            val link = attrs.single { it.getNamedItem("Target").nodeValue == "styles.xml" }
            assertEquals("http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles",
                link.getNamedItem("Type").nodeValue)
        }
    }

    @Test fun defaultFormatResolvesToStyleZero() {
        ZipFile(book()).use { z ->
            val doc = z.xml("xl/styles.xml")
            assertEquals("http://schemas.openxmlformats.org/spreadsheetml/2006/main", doc.documentElement.namespaceURI)
            for (name in listOf("fonts", "fills", "borders", "cellStyleXfs", "cellXfs", "cellStyles")) {
                val element = doc.getElementsByTagName(name).item(0)
                val count = (0 until element.childNodes.length).count { element.childNodes.item(it).nodeType.toInt() == 1 }
                assertEquals(if (name == "fills") 2 else 1, count)
                assertEquals(count.toString(), element.attributes.getNamedItem("count").nodeValue)
            }
            val xf = doc.getElementsByTagName("xf").item(1)
            for (field in listOf("xfId", "numFmtId", "fontId", "fillId", "borderId"))
                assertEquals("0", xf.attributes.getNamedItem(field).nodeValue)
        }
    }

    @Test fun styledWorkbookPreservesInlineTextBlankZeroAndEmptySheets() {
        ZipFile(book()).use { z ->
            for (i in 1..7) {
                val doc = z.xml("xl/worksheets/sheet$i.xml")
                assertEquals(if (i == 1) 3 else 2, doc.getElementsByTagName("row").length)
                assertEquals(0, doc.getElementsByTagName("f").length)
                if (i != 1) continue
                val cells = doc.getElementsByTagName("c")
                val byRef = (0 until cells.length).map { cells.item(it) }.associateBy { it.attributes.getNamedItem("r").nodeValue }
                assertEquals("inlineStr", byRef.getValue("A3").attributes.getNamedItem("t").nodeValue)
                assertEquals("=茶&饭", byRef.getValue("A3").textContent)
                assertFalse("B3" in byRef)
                assertEquals("0.00", byRef.getValue("C3").textContent)
            }
        }
    }
}
