package com.menuapp.backend.recognition

import com.fasterxml.jackson.databind.JsonNode
import java.text.Normalizer

internal data class PairedPrice(
    val region: Int, val text: String, val amount: Long?, val unit: String?,
    val role: String, val spec: String?, val reason: String,
    val specRegions: List<Int> = emptyList(),
)

internal data class PairedDish(
    val rawName: String, val name: String, val regions: List<Int>, val category: String?,
    val hint: String, val reasons: List<String>, val prices: List<PairedPrice>,
    val categoryRegion: Int? = null, val relations: List<PairedRelation> = emptyList(),
)

internal data class PairedRelation(
    val kind: String, val region: Int, val text: String,
    val evidence: List<Int> = emptyList(), val details: Map<String, Any?> = emptyMap(),
)

internal object MenuPairing {
    private data class Word(val index: Int, val raw: String, val text: String,
        val x: Double, val y: Double, val right: Double, val height: Double)
    private val money = Regex("""(?<![0-9.])(?:[¥￥]\s*)?([0-9]{1,10}(?:\.[0-9]{1,2})?)\s*(?:元)?(?:\s*(?:[/／]|每)\s*(公斤|千克|100克|100g|kg|500g|斤|克|份|碗|例|个|人|锅|串|只|套|瓶|杯|罐|盒|袋|块))?(?:\s*[/／]\s*(小份|大份|中份|小杯|中杯|大杯|小|中|大))?""", RegexOption.IGNORE_CASE)
    private val weight = setOf("斤", "kg", "公斤", "千克", "克", "100克", "100g", "500g")
    private val spec = Regex("""^(小份|大份|中份|小碗|大碗|中碗|单人份|双人份)$""")
    private val category = Regex("""^(热菜|凉菜|小吃|小食|主食|汤类|饮品|套餐|饮料|招牌菜|.{1,12}(?:系列|分类))[:：]?$""")
    private val pageTitle = Regex("""^.{0,24}菜单(?:\s*[·:|—-]\s*.{1,24})?$""")
    private val timeStamp = Regex("""^(?:\d{4}[-/.年]\d{1,2}[-/.月]\d{1,2}日?\s+)?(?:[01]?\d|2[0-3]):[0-5]\d(?::[0-5]\d)?$""")
    private val restaurantTitle = Regex("""^.{1,24}(?:餐厅|餐馆|饭店|酒楼|食府|小馆|大排档)$""")
    private val promoLabel = Regex("""原价|划线价|优惠价|折后价|会员价|现价""")
    private val relationLabel = Regex("""^(套餐包含|包含|组成|自选|可选|加料)\s*[:：]""")

    fun pair(input: List<OcrRegion>): List<PairedDish> {
        val words = input.mapIndexedNotNull { index, region ->
            if (region.polygon.size < 3 || region.text.isBlank()) return@mapIndexedNotNull null
            val box = region.polygon
            val top = box.minOf { it.y }
            val bottom = box.maxOf { it.y }
            val text = normalize(region.text)
            if (timeStamp.matches(text)) return@mapIndexedNotNull null
            Word(index, region.text, text, box.minOf { it.x }, (top + bottom) / 2,
                box.maxOf { it.x }, bottom - top)
        }
        if (words.isEmpty()) return emptyList()
        val typical = words.map { it.height }.sorted()[words.size / 2].coerceIn(.012, .11)
        val rows = mutableListOf<MutableList<Word>>()
        words.sortedBy { it.y }.forEach { word ->
            val last = rows.lastOrNull()
            if (last != null && word.y - last.first().y <= typical * .55) last.add(word)
            else rows.add(mutableListOf(word))
        }
        val cuts = detectGutters(rows)
        val out = mutableListOf<PairedDish>()
        for (column in 0..cuts.size) {
            var currentCategory: String? = null
            var categoryRegion: Int? = null
            var previousY = -1.0
            var previousStart = 0.0
            val columnStart = out.size
            for ((rowIndex, row) in rows.withIndex()) {
                val same = row.filter { w -> cuts.count { w.x > it } == column }.sortedBy { it.x }
                if (same.isEmpty()) continue
                val rowY = same.first().y
                val text = same.joinToString(" ") { it.text }
                val near = out.size > columnStart && previousY >= 0 && rowY - previousY <= typical * 2.6
                val relation = relationLabel.find(text)
                if (relation != null) {
                    if (out.size > columnStart && previousY >= 0 && rowY - previousY <= typical * 3.5) {
                        val previous = out.last()
                        val isCombo = relation.groupValues[1] in setOf("套餐包含", "包含", "组成")
                        val kind = if (isCombo) "combo_component" else "option"
                        if (!isCombo || previous.hint == "combo") {
                            out[out.lastIndex] = previous.copy(relations = previous.relations +
                                same.map { PairedRelation(kind, it.index, it.raw) })
                        }
                    }
                    continue
                }
                val names = same.filter { cleanedName(it.text).isNotBlank() && !promoLabel.matches(it.text) }
                val rawName = names.joinToString(" ") { cleanedName(it.text) }.trim()
                val sameRowPrices = same.flatMap { word -> prices(word, text) }
                if (rowY <= .15 && sameRowPrices.isEmpty() && restaurantTitle.matches(text)) {
                    previousY = -1.0
                    continue
                }
                if (sameRowPrices.isEmpty() && category.matches(text)) {
                    currentCategory = text.trimEnd(':', '：')
                    categoryRegion = same.first().index
                    previousY = -1.0
                    continue
                }
                if (rowIndex == 0 && row.size == 1 && rowY <= .12 && sameRowPrices.isEmpty() && pageTitle.matches(text)) continue
                if ((rawName.isEmpty() || spec.matches(rawName)) && sameRowPrices.isNotEmpty()) {
                    if (near) {
                        val previous = out.last()
                        val explicit = rawName.takeIf { spec.matches(it) }
                        out[out.lastIndex] = previous.copy(
                            hint = when {
                                previous.hint in setOf("combo","add_on","measured") -> previous.hint
                                sameRowPrices.any { it.role == "weight" } -> "measured"
                                explicit != null || sameRowPrices.any { it.spec != null } -> "variant"
                                else -> previous.hint
                            },
                            prices = previous.prices + sameRowPrices.map { price ->
                                price.copy(spec = explicit ?: price.spec, reason = if (explicit == null) "BELOW_SAME_COLUMN" else "SPEC_ROW")
                            },
                            reasons = (previous.reasons + if (explicit == null) "PRICE_BELOW" else "SPEC_GROUP").distinct(),
                        )
                    }
                    previousY = rowY
                    continue
                }
                if (rawName.isBlank()) continue
                val separateDishes = splitPricedDishes(same)
                if (separateDishes.isNotEmpty()) {
                    out.addAll(separateDishes.map { (name, price) ->
                        val dishName = cleanedName(name.text)
                        PairedDish(dishName, dishName, listOf(name.index), currentCategory, "fixed",
                            listOf("SAME_ROW_SPLIT"), listOf(price), categoryRegion)
                    })
                    previousY = -1.0
                    continue
                }
                val nameRegions = names.map { it.index }.distinct()
                val previous = out.lastOrNull()
                val start = names.first().x
                val wrap = near && previous != null && previous.prices.isEmpty() && sameRowPrices.isNotEmpty() &&
                    rowY - previousY < typical * 1.62 && start - previousStart in .018..0.11 &&
                    previous.category == currentCategory && !rawName.contains("套餐")
                val hint = when {
                    sameRowPrices.any { it.unit in weight } -> "measured"
                    rawName.contains("套餐") || rawName.contains("组合") -> "combo"
                    rawName.startsWith("加料") || rawName in setOf("加蛋", "加饭", "加面", "加肉") -> "add_on"
                    sameRowPrices.any { it.spec != null } -> "variant"
                    else -> "fixed"
                }
                val reasons = buildList {
                    add(if (cuts.isEmpty()) "ROW" else "COLUMN_ROW")
                    if (sameRowPrices.isEmpty()) add("NO_PRICE")
                    if (sameRowPrices.size > 1) add("MULTIPLE_PRICES")
                    if (names.size > 1 && sameRowPrices.size > 1) add("AMBIGUOUS_SPLIT")
                    if (wrap) add("POSSIBLE_WRAP")
                }
                val raw = if (wrap) previous!!.rawName + "\n" + rawName else rawName
                val dish = PairedDish(raw, raw.replace(Regex("\\s+"), " "),
                    if (wrap) previous!!.regions + nameRegions else nameRegions, currentCategory, hint, reasons,
                    if ("AMBIGUOUS_SPLIT" in reasons) sameRowPrices.map { it.copy(reason = "AMBIGUOUS_SAME_ROW") }
                    else sameRowPrices, categoryRegion)
                if (wrap) out[out.lastIndex] = dish else out.add(dish)
                previousY = rowY
                previousStart = start
            }
        }
        return out
    }

    private fun splitPricedDishes(row: List<Word>): List<Pair<Word, PairedPrice>> {
        if (row.size < 4 || row.size % 2 != 0) return emptyList()
        val pairs = row.chunked(2).map { (name, price) ->
            val dishName = cleanedName(name.text)
            val candidate = prices(price, price.text).singleOrNull()
            if (dishName.isBlank() || spec.matches(dishName) || category.matches(dishName) ||
                dishName.contains("套餐") || dishName.contains("组合") || dishName.startsWith("加") ||
                promoLabel.containsMatchIn(name.text) || matches(name.text).isNotEmpty() ||
                cleanedName(price.text).isNotBlank() || candidate == null || candidate.role != "sale" ||
                candidate.spec != null || candidate.amount == null) return emptyList()
            name to candidate
        }
        return pairs
    }

    private fun detectGutters(rows: List<List<Word>>): List<Double> {
        val evidence = mutableListOf<Pair<Double, Double>>()
        rows.forEach { row ->
            val sorted = row.sortedBy { it.x }
            for (i in 1 until sorted.lastIndex) {
                val left = sorted[i]
                val right = sorted[i+1]
                if (right.x - left.right >= .055 && prices(left, left.text).isNotEmpty() &&
                    cleanedName(right.text).isNotBlank() && sorted.take(i).any { cleanedName(it.text).isNotBlank() } &&
                    sorted.drop(i+1).any { prices(it, it.text).isNotEmpty() }) {
                    evidence.add(left.right to right.x)
                }
            }
        }
        val cuts = mutableListOf<Double>()
        evidence.sortedBy { it.first }.forEach { (left, right) ->
            val midpoint = (left + right) / 2
            if (cuts.none { kotlin.math.abs(it-midpoint) < .10 } && evidence.count { midpoint in it.first..it.second } >= 2) {
                cuts.add(midpoint)
            }
        }
        return cuts
    }

    private fun matches(text: String) = money.findAll(text).filter { match ->
        val v = match.value.trim()
        v.contains('元') || v.contains('¥') || v.contains('￥') || match.groups[2] != null || match.groups[3] != null ||
            text.trim() == v || ((match.range.first == 0 || text[match.range.first-1].isWhitespace() ||
            promoLabel.containsMatchIn(text.take(match.range.first))) &&
            (match.range.last == text.lastIndex || text[match.range.last+1].isWhitespace()))
    }.toList()

    private fun cleanedName(text: String): String {
        val builder = StringBuilder(text)
        matches(text).asReversed().forEach { builder.delete(it.range.first, it.range.last+1) }
        return promoLabel.replace(builder.toString(), "").trim(' ', '·', '.', ':', '：', '-', '/', '、')
    }

    private fun prices(word: Word, row: String): List<PairedPrice> = matches(word.text).map {
        val hasYuan = it.value.any { char -> char in "元¥￥" }
        val amount = if (hasYuan) it.groupValues[1].toBigDecimal().movePointRight(2).longValueExact() else null
        val unit = it.groups[2]?.value?.lowercase()
        val prefix = word.text.take(it.range.first)
        val role = when {
            unit in weight -> "weight"
            promoLabel.findAll(prefix).lastOrNull()?.value in listOf("原价","划线价") -> "original"
            promoLabel.containsMatchIn(prefix) -> "promotion"
            word.text.contains("加料") || row.startsWith("加料") -> "add_on"
            else -> "sale"
        }
        val original = word.raw.trim()
        val raw = original.takeIf { source -> source.length == word.text.length }?.substring(it.range)
            ?.takeIf { source -> normalize(source) == it.value.trim() }?.trim() ?: word.raw
        PairedPrice(word.index, raw, amount, unit, role, it.groups[3]?.value, "SAME_ROW")
    }

    fun evidenceName(text: String) = cleanedName(normalize(text))

    fun isNonDishMetadata(region: OcrRegion): Boolean {
        val text = normalize(region.text)
        val position = (region.previewPolygon ?: region.polygon).map { it.y }.average()
        return timeStamp.matches(text) || category.matches(text) ||
            (position <= .15 && (pageTitle.matches(text) || restaurantTitle.matches(text)))
    }

    fun evidencePrices(index: Int, text: String) =
        prices(Word(index, text, normalize(text), 0.0, 0.0, 0.0, 0.0), text)

    fun denseOriginalCount(layout: JsonNode?, regionCount: Int): Int? =
        layout?.path("originalRegionCount")?.takeIf(JsonNode::isInt)?.intValue()?.takeIf { it in 1..regionCount }

    fun denseOutput(evidence: List<SemanticRegion>, layout: JsonNode?): SemanticOutput? {
        if (layout?.path("priceAnchoredRows")?.asBoolean() != true) return null
        val dishes = pairPriceAnchoredRows(evidence.map { it.ocr }, layout) ?: return null
        val used = dishes.flatMap { it.regions + it.prices.map(PairedPrice::region) }.toSet()
        val originals = denseOriginalCount(layout, evidence.size)?.let(evidence::take) ?: evidence
        return SemanticOutput(dishes.map(::SemanticDish), originals.filterIndexed { index, _ -> index !in used }.map { it.id })
    }

    fun pairPriceAnchoredRows(regions: List<OcrRegion>, layout: JsonNode? = null): List<PairedDish>? {
        if (layout != null && !layout.path("priceAnchoredRows").asBoolean()) return null
        if (layout?.has("originalRegionCount") == true || layout?.has("denseRows") == true) {
            val originalCount = denseOriginalCount(layout, regions.size) ?: return null
            val rows = layout.path("denseRows")
            if (!rows.isArray || rows.isEmpty || regions.withIndex().any { (index, region) ->
                region.readingOrder != index + 1
            }) return null
            val used = mutableSetOf<Int>()
            val dishes = mutableListOf<PairedDish>()
            for (row in rows) {
                if (!row.isArray || row.size() !in 1..2 || row.any { !it.isInt || it.intValue() !in 1..regions.size }) return null
                val indexes = row.map { it.intValue() - 1 }
                if (!indexes.all(used::add)) return null
                val name = indexes.first()
                if (indexes.size == 1) {
                    if (name >= originalCount) return null
                    val region = regions[name]
                    val normalized = normalize(region.text)
                    if (normalized.isNotBlank() && !isNonDishMetadata(region) && evidencePrices(name, region.text).none { it.amount != null }) {
                        dishes += PairedDish(region.text, normalized, listOf(name), null, "fixed",
                            listOf("PRICE_ANCHORED_ROW", "MISSING_PRICE"), emptyList())
                    }
                } else {
                    val price = indexes[1]
                    if (name < originalCount || price >= originalCount) return null
                    dishes += anchoredDish(regions, name, price) ?: return null
                }
            }
            if ((originalCount until regions.size).any { it !in used } || dishes.none { it.prices.isNotEmpty() }) return null
            return dishes
        }
        if (regions.isEmpty() || regions.size % 2 != 0) return null
        return regions.indices.step(2).map { anchoredDish(regions, it, it + 1) ?: return null }
    }

    private fun anchoredDish(regions: List<OcrRegion>, nameIndex: Int, priceIndex: Int): PairedDish? {
        val nameRegion = regions[nameIndex]
        val name = normalize(nameRegion.text)
        if (name.isBlank() || isNonDishMetadata(nameRegion)) return null
        val price = evidencePrices(priceIndex, regions[priceIndex].text).singleOrNull()
            ?.takeIf { it.amount != null && it.role == "sale" && it.spec == null } ?: return null
        return PairedDish(nameRegion.text, name, listOf(nameIndex), null, "fixed",
            listOf("PRICE_ANCHORED_ROW"), listOf(price.copy(reason = "PRICE_ANCHORED_ROW")))
    }

    private fun normalize(text: String) = Normalizer.normalize(text, Normalizer.Form.NFKC).trim()
}
