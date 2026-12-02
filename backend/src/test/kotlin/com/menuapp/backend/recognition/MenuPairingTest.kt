package com.menuapp.backend.recognition

import com.fasterxml.jackson.databind.ObjectMapper
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import java.nio.file.Path

class MenuPairingTest {
    @Test
    fun `recorded two column OCR drops the title and preserves every dish`() {
        val fixture = Path.of("..", "docs", "testing", "fixtures", "qwen-live-api-smoke-v0.1", "ocr-regions.json")
        val recorded = ObjectMapper().readTree(fixture.toFile())["regions"].map { region ->
            val polygon = region["preview_polygon"].map { OcrPoint(it["x"].asDouble(), it["y"].asDouble()) }
            OcrRegion(region["text"].asText(), polygon, region["confidence"].asDouble(), region["reading_order"].asInt())
        }
        assertEquals(12, recorded.size)
        val items = MenuPairing.pair(recorded)
        val expected = mapOf(
            "红烧排骨" to ("热菜" to 3800L), "凉拌黄瓜" to ("凉菜" to 1200L),
            "番茄炒蛋" to ("热菜" to 2800L), "凉拌木耳" to ("凉菜" to 1600L),
            "清炒时蔬" to ("热菜" to null),
        )
        assertEquals(5, items.size)
        assertEquals(expected, items.associate { it.name to (it.category to it.prices.singleOrNull()?.amount) })
        assertTrue(items.single { it.name == "清炒时蔬" }.prices.isEmpty())
        assertTrue(items.filter { it.name != "清炒时蔬" }.all { it.prices.single().unit == "份" })
    }

    @Test
    fun `unpriced dish at the top remains a candidate`() {
        val items = MenuPairing.pair(listOf(box("招牌时蔬", .03, .02), box("凉菜", .03, .13),
            box("凉拌黄瓜", .03, .22), box("12元", .58, .22)))
        assertEquals(listOf("招牌时蔬", "凉拌黄瓜"), items.map { it.name })
        assertTrue(items.first().prices.isEmpty())
        assertEquals("凉菜", items.last().category)
    }

    @Test
    fun `ordinary two column menu preserves row prices category and missing amount`() {
        val rows = listOf(
            box("热菜", .03,.10), box("凉菜", .56,.10),
            box("红烧肉",.03,.20), box("38元",.37,.20), box("拍黄瓜",.56,.20), box("12元",.86,.20),
            box("酸菜鱼",.03,.28), box("68元",.37,.28), box("凉拌木耳",.56,.28), box("16元",.86,.28),
            box("时蔬",.03,.41),
        )
        val items = MenuPairing.pair(rows).associateBy { it.name }
        assertEquals(setOf("红烧肉","酸菜鱼","拍黄瓜","凉拌木耳","时蔬"),items.keys)
        assertEquals(3800L, items.getValue("红烧肉").prices.single().amount)
        assertEquals(1200L, items.getValue("拍黄瓜").prices.single().amount)
        assertEquals("凉菜", items.getValue("凉拌木耳").category)
        assertTrue(items.getValue("时蔬").prices.isEmpty())
    }

    @Test
    fun `wrap adjacent price below separate original and promotional prices are retained`() {
        val rows = listOf(box("蒜蓉",.05,.08),box("粉丝",.08,.117),box("22元",.66,.117),
            box("奶茶",.05,.25),box("原价18元 优惠价12元",.58,.25,.36),
            box("手工饺子",.05,.40),box("29元",.65,.446))
        val items = MenuPairing.pair(rows).associateBy { it.name }
        assertEquals(listOf(0,1), items.getValue("蒜蓉 粉丝").regions)
        assertTrue("POSSIBLE_WRAP" in items.getValue("蒜蓉 粉丝").reasons)
        assertEquals(setOf("original","promotion"),items.getValue("奶茶").prices.map { it.role }.toSet())
        assertEquals("BELOW_SAME_COLUMN",items.getValue("手工饺子").prices.single().reason)
    }

    @Test
    fun `special food preserves measured combo and add on independently of selling unit`() {
        val rows = listOf(box("麻辣烫",.05,.18),box("32元/斤",.57,.225),
            box("双人套餐",.05,.29),box("60元",.57,.29),box("加蛋",.05,.43),box("3元",.57,.43))
        val items = MenuPairing.pair(rows).associateBy { it.name }
        val measured = items.getValue("麻辣烫")
        assertEquals("measured",measured.hint)
        assertEquals("斤",measured.prices.single().unit)
        assertEquals(3200L,measured.prices.single().amount)
        assertEquals("combo",items.getValue("双人套餐").hint)
        assertEquals("add_on",items.getValue("加蛋").hint)
    }

    @Test
    fun `coordinates drive pairing independently of incoming OCR order while original text survives normalization`() {
        val rows = listOf(box("３９／大", .60, .28), box("小食", .05, .12), box("￥２６／小", .35, .28),
            box("测试虾", .05, .28))
        val item = MenuPairing.pair(rows).single()
        assertEquals("测试虾", item.name)
        assertEquals("小食", item.category)
        assertEquals(1, item.categoryRegion)
        assertEquals("variant", item.hint)
        val prices = item.prices.associateBy { it.spec }
        assertEquals("￥２６／小", prices.getValue("小").text)
        assertEquals(2600L, prices.getValue("小").amount)
        assertEquals("３９／大", prices.getValue("大").text)
        assertNull(prices.getValue("大").amount)
    }

    @Test
    fun `screen metadata is excluded and alternating same row dishes keep their own prices`() {
        val rows = listOf(
            box("14:32", .05, .03), box("示例餐馆", .33, .08),
            box("红烧肉", .05, .25), box("38元", .25, .25),
            box("拍黄瓜", .39, .25), box("12元", .60, .25),
            box("清炒时蔬", .05, .40),
        )
        val items = MenuPairing.pair(rows)
        assertEquals(listOf("红烧肉", "拍黄瓜", "清炒时蔬"), items.map { it.name })
        assertEquals(listOf(3800L, 1200L), items.take(2).map { it.prices.single().amount })
        assertEquals(listOf(listOf(2), listOf(4), listOf(6)), items.map { it.regions })
        assertTrue(items.last().prices.isEmpty())
    }

    @Test
    fun `price anchored rows remain separate even at identical height`() {
        val rows = listOf(box("青椒炒牛肉", .08, .3), box("30元", .31, .3),
            box("外婆菜炒肉", .4, .3), box("14元", .57, .3), box("肉沫粉丝", .67, .3), box("12元", .87, .3))
        val items = requireNotNull(MenuPairing.pairPriceAnchoredRows(rows))
        assertEquals(listOf("青椒炒牛肉", "外婆菜炒肉", "肉沫粉丝"), items.map { it.name })
        assertEquals(listOf(3000L, 1400L, 1200L), items.map { it.prices.single().amount })
        assertEquals(listOf(1, 3, 5), items.map { it.prices.single().region })
        assertNull(MenuPairing.pairPriceAnchoredRows(rows.dropLast(1)))
    }

    private fun box(text: String,x: Double,y: Double,w: Double=.09) = OcrRegion(text,
        listOf(OcrPoint(x,y),OcrPoint(x+w,y),OcrPoint(x+w,y+.028),OcrPoint(x,y+.028)))
}
