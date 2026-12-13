package com.menuapp.android.menu

import java.io.File
import java.util.zip.ZipFile
import javax.xml.parsers.SAXParserFactory
import org.xml.sax.Attributes
import org.xml.sax.helpers.DefaultHandler
import java.io.Writer
import java.math.BigDecimal
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

internal data class ReferenceSheet(val name: String, val headers: List<String>, val rows: List<List<Any?>>)

private const val MAIN = "http://schemas.openxmlformats.org/spreadsheetml/2006/main"
private const val REL = "http://schemas.openxmlformats.org/officeDocument/2006/relationships"
private const val PACKAGE_REL = "http://schemas.openxmlformats.org/package/2006/relationships"

internal fun writeReferenceWorkbook(file: File, label: String, sheets: List<ReferenceSheet>) {
    ZipOutputStream(file.outputStream().buffered()).use { zip ->
        fun entry(path: String, write: Writer.() -> Unit) {
            zip.putNextEntry(ZipEntry(path))
            zip.writer(Charsets.UTF_8).apply { write(); flush() }
            zip.closeEntry()
        }
        entry("[Content_Types].xml") {
            append("""<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
                <Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
                <Default Extension="xml" ContentType="application/xml"/>
                <Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/>""")
            sheets.indices.forEach { i ->
                append("""<Override PartName="/xl/worksheets/sheet${i + 1}.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>""")
            }
            append("""<Override PartName="/xl/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml"/>""")
            append("</Types>")
        }
        entry("_rels/.rels") {
            append("""<Relationships xmlns="$PACKAGE_REL"><Relationship Id="rId1" Type="$REL/officeDocument" Target="xl/workbook.xml"/></Relationships>""")
        }
        entry("xl/workbook.xml") {
            append("""<workbook xmlns="$MAIN" xmlns:r="$REL"><bookViews><workbookView/></bookViews><sheets>""")
            sheets.forEachIndexed { i, sheet ->
                append("""<sheet name="${escapeXml(sheet.name)}" sheetId="${i + 1}" r:id="rId${i + 1}"/>""")
            }
            append("</sheets></workbook>")
        }
        entry("xl/_rels/workbook.xml.rels") {
            append("""<Relationships xmlns="$PACKAGE_REL">""")
            sheets.indices.forEach { i ->
                append("""<Relationship Id="rId${i + 1}" Type="$REL/worksheet" Target="worksheets/sheet${i + 1}.xml"/>""")
            }
            append("""<Relationship Id="rIdStyles" Type="$REL/styles" Target="styles.xml"/>""")
            append("</Relationships>")
        }
        // The OnePlus system reader renders blank grids without a default style.
        // Unstyled cells use cellXfs[0], so the worksheet data stays unchanged.
        entry("xl/styles.xml") {
            append("""<styleSheet xmlns="$MAIN">
                <fonts count="1"><font><sz val="11"/><name val="Calibri"/></font></fonts>
                <fills count="2"><fill><patternFill patternType="none"/></fill><fill><patternFill patternType="gray125"/></fill></fills>
                <borders count="1"><border><left/><right/><top/><bottom/><diagonal/></border></borders>
                <cellStyleXfs count="1"><xf numFmtId="0" fontId="0" fillId="0" borderId="0"/></cellStyleXfs>
                <cellXfs count="1"><xf numFmtId="0" fontId="0" fillId="0" borderId="0" xfId="0"/></cellXfs>
                <cellStyles count="1"><cellStyle name="Normal" xfId="0" builtinId="0"/></cellStyles>
            </styleSheet>""")
        }
        sheets.forEachIndexed { i, sheet ->
            entry("xl/worksheets/sheet${i + 1}.xml") {
                append("""<worksheet xmlns="$MAIN"><sheetViews><sheetView workbookViewId="0"><pane ySplit="2" topLeftCell="A3" activePane="bottomLeft" state="frozen"/></sheetView></sheetViews><cols>""")
                sheet.headers.forEachIndexed { column, header ->
                    val width = if (header.endsWith("键")) 39 else if (header in setOf("描述", "详细原因", "修复建议", "ZIP 相对路径")) 48 else 22
                    append("""<col min="${column + 1}" max="${column + 1}" width="$width" customWidth="1"/>""")
                }
                append("</cols><sheetData>")
                row(1, listOf(label))
                row(2, sheet.headers)
                sheet.rows.forEachIndexed { index, cells -> row(index + 3, cells) }
                append("</sheetData></worksheet>")
            }
        }
    }
}

private fun Writer.row(number: Int, cells: List<Any?>) {
    if (number > 1048576) throw MenuRequestException("数据行超出 XLSX 限制，请减少导出商品。")
    append("""<row r="$number">""")
    cells.forEachIndexed { col, value ->
        val ref = "${('A' + col)}$number"
        when (value) {
            null, "" -> Unit
            is BigDecimal -> {
                // Excel rounds numeric cells beyond 15 significant digits.
                val exact = value.toPlainString()
                if (value.stripTrailingZeros().precision() > 15)
                    append("""<c r="$ref" t="inlineStr"><is><t>$exact</t></is></c>""")
                else append("""<c r="$ref"><v>$exact</v></c>""")
            }
            is Int -> append("""<c r="$ref"><v>$value</v></c>""")
            else -> append("""<c r="$ref" t="inlineStr"><is><t xml:space="preserve">${escapeXml(value.toString())}</t></is></c>""")
        }
    }
    append("</row>")
}

private fun escapeXml(value: String): String = buildString {
    if (value.length > 32767) throw MenuRequestException("单元格文字超过 XLSX 限制，请核对商品资料。")
    var index = 0
    while (index < value.length) {
        val code = Character.codePointAt(value, index)
        index += Character.charCount(code)
        when (code) {
            38 -> append("&amp;")
            60 -> append("&lt;")
            62 -> append("&gt;")
            34 -> append("&quot;")
            13 -> append("&#13;")
            9, 10, in 32..0xd7ff, in 0xe000..0xfffd, in 0x10000..0x10ffff -> appendCodePoint(code)
            else -> throw MenuRequestException("文字包含 XLSX 不支持的控制字符，请核对商品资料。")
        }
    }
}

internal fun verifyWorkbook(file: File, sheets: List<ReferenceSheet>) {
    val expected = listOf("商品信息", "SKU规格", "套餐组成", "口味与加料", "商品分类", "图片索引", "待处理清单")
    val names = mutableListOf<String>()
    val parser = SAXParserFactory.newInstance().apply { isNamespaceAware = true }.newSAXParser()
    ZipFile(file).use { zip ->
        fun read(path: String): Int {
            val entry = zip.getEntry(path) ?: throw java.io.IOException(path)
            var rows = 0
            zip.getInputStream(entry).use { input ->
                parser.parse(input, object : DefaultHandler() {
                    override fun startElement(uri: String, local: String, q: String, attrs: Attributes) {
                        if (local == "sheet") names.add(attrs.getValue("name"))
                        if (local == "row") rows++
                        if (local == "f") throw java.io.IOException("Unexpected formula")
                    }
                })
            }
            return rows
        }
        listOf("[Content_Types].xml", "_rels/.rels", "xl/workbook.xml", "xl/_rels/workbook.xml.rels", "xl/styles.xml").forEach { read(it) }
        if (names != expected || names != sheets.map { it.name }) throw java.io.IOException("Sheet names")
        sheets.forEachIndexed { i, sheet ->
            if (read("xl/worksheets/sheet${i+1}.xml") != sheet.rows.size + 2) throw java.io.IOException(sheet.name)
        }
    }
}
