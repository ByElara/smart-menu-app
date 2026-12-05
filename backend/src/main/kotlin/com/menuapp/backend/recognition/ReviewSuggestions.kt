package com.menuapp.backend.recognition

import com.fasterxml.jackson.databind.JsonNode
import com.menuapp.backend.menu.ProductDetailsInput
import java.util.UUID

internal object ReviewSuggestions {
    private val cupSize = Regex("大杯|中杯|小杯")
    private val cupWithVolume = Regex("""((?:大杯|中杯|小杯)\s*\(\s*(?:约\s*)?\d+(?:\.\d+)?\s*(?:ml|毫升|l|升)\s*\))\s*(?:(\d+(?:\.\d{1,2})?)\s*元)?""", RegexOption.IGNORE_CASE)
    private val cupSeparator = Regex("""[\s.,，。;；、/|]*""")
    private val cupDrink = Regex("奶茶|咖啡|拿铁|奶盖|果茶|冰沙")
    private val bottled = Regex("矿泉水|纯净水|瓶装|饮料|可乐|雪碧")
    private val dish = Regex("盖浇饭|饭|面|披萨|汉堡|炒|煮|蒸|炸|烤|烧|拌|煸|汤|回锅|肉丝|腊肉|肉沫|肉末|肥肠|鸡杂|辣子鸡|豆腐|粉丝|猪耳|一碗香|饺")
    private val size = Regex("""\d+(?:\.\d+)?\s*(?:毫升|千克|公斤|英寸|厘米|克|寸|ml|kg|cm|g|L)(?![A-Za-z])""",
        RegexOption.IGNORE_CASE)
    private val ingredientWords = listOf("芝士", "咖喱", "牛肉", "猪肉", "鸡肉", "鸭肉", "羊肉", "番茄",
        "青椒", "洋葱", "香菇", "豆腐", "鸡蛋", "牛奶", "土豆", "黄瓜", "木耳", "豆角", "粉丝", "面粉")
    private val uncertain = setOf("AMBIGUOUS_SPLIT", "POSSIBLE_WRAP", "SEMANTIC_NAME_UNCLEAR",
        "SEMANTIC_AMBIGUOUS_PAIR", "SEMANTIC_PRICE_UNCLEAR", "SEMANTIC_UNIT_UNCLEAR")

    fun details(name: String, suggestion: ProductDetailsInput?) = ProductDetailsInput(
        suggestion?.ingredients ?: (ingredientWords.filter(name::contains) +
            listOfNotNull("面粉".takeIf { "披萨" in name })).distinct()
            .takeIf { it.isNotEmpty() }?.joinToString("、"),
        size.find(name)?.value ?: suggestion?.portion ?: cupSize.find(name)?.value,
    )

    private fun unit(name: String): String? = when {
        cupSize.containsMatchIn(name) -> cupSize.find(name)?.value
        cupDrink.containsMatchIn(name) -> "杯"
        "罐装" in name -> "罐"
        "盒装" in name -> "盒"
        bottled.containsMatchIn(name) -> "瓶"
        dish.containsMatchIn(name) -> "份"
        else -> null
    }

    // One OCR region may contain several labeled cups, including one without a price.
    private fun splitCupSku(sku: ReviewSku, candidates: List<JsonNode>): List<ReviewSku>? {
        val evidence = candidates.singleOrNull { it.path("id").asText() == sku.candidateId?.toString() } ?: return null
        val amount = sku.amount ?: return null
        if (sku.name.trim() != evidence.path("suggested_spec").asText("").trim() ||
            amount != evidence.path("amount_minor").longValue()) return null
        val text = java.text.Normalizer.normalize(evidence.path("ocr_text").asText(), java.text.Normalizer.Form.NFKC)
        val matches = cupWithVolume.findAll(text).toList()
        if (matches.size < 2 || matches.count { it.groupValues[2].isNotEmpty() } != 1) return null
        var end = 0
        val split = matches.map { match ->
            if (!cupSeparator.matches(text.substring(end, match.range.first))) return null
            end = match.range.last + 1
            val name = match.groupValues[1]
            val label = cupSize.find(name)?.value ?: return null
            val priced = match.groupValues[2].takeIf(String::isNotEmpty)
            if (priced != null && priced.toBigDecimal().movePointRight(2).compareTo(amount.toBigDecimal()) != 0) return null
            ReviewSku(name, label, amount.takeIf { priced != null }, sku.candidateId.takeIf { priced != null })
        }
        return split.takeIf { cupSeparator.matches(text.substring(end)) && it.map(ReviewSku::unit).distinct().size == it.size }
    }

    fun prefill(edit: ReviewEdit, hint: String, reasons: List<String>, candidates: List<JsonNode>): ReviewEdit {
        val details = details(edit.name, edit.details)
        if (edit.mode == "variant") {
            val proposed = if (edit.skus.isEmpty() && !edit.draftOnly) {
                val price = candidates.singleOrNull { it.path("price_role").asText() == "sale" &&
                    it.path("amount_minor").isIntegralNumber }
                price?.let {
                    splitCupSku(ReviewSku(it.path("suggested_spec").asText(""), "",
                        it.path("amount_minor").longValue(), UUID.fromString(it.path("id").asText())), candidates)
                }.orEmpty()
            } else edit.skus.flatMap { splitCupSku(it, candidates) ?: listOf(it) }
            return edit.copy(details = details, skus = proposed.map { sku ->
                val labeled = cupSize.find(sku.name)?.value ?: sku.name.takeIf {
                    it in setOf("小", "中", "大") && cupDrink.containsMatchIn(edit.name)
                }?.plus("杯")
                sku.copy(unit = sku.unit.ifBlank { labeled ?: unit(edit.name).orEmpty() })
            })
        }
        if (hint != "fixed" || edit.draftOnly || reasons.any(uncertain::contains)) {
            return edit.copy(details = details)
        }
        val sale = candidates.filter { it.path("price_role").asText() == "sale" }
        val price = sale.singleOrNull()?.takeIf { it.path("amount_minor").isIntegralNumber && it.path("suggested_spec").isNull }
        return edit.copy(
            amount = edit.amount ?: price?.path("amount_minor")?.longValue(),
            unit = edit.unit ?: price?.path("billing_unit")?.textValue()?.let {
                if (it == "杯") cupSize.find(edit.name)?.value ?: it else it
            } ?: unit(edit.name),
            candidateId = edit.candidateId ?: price?.path("id")?.textValue()?.let(UUID::fromString),
            draftOnly = edit.draftOnly || (edit.amount == null && candidates.isEmpty()),
            details = details,
        )
    }

    fun canBulkConfirm(edit: ReviewEdit, hint: String, reasons: List<String>, reviewed: Boolean): Boolean {
        if (edit.name.isBlank() || hint == "add_on") return false
        if (!reviewed && reasons.any(uncertain::contains)) return false
        if (edit.draftOnly) return edit.amount == null && edit.skus.none { it.amount != null }
        return when (hint) {
            "fixed" -> edit.mode == "fixed" && edit.amount != null && !edit.unit.isNullOrBlank() && edit.skus.isEmpty()
            "variant" -> edit.mode == "variant" && edit.skus.isNotEmpty() &&
                edit.skus.map { it.name.trim().lowercase() }.distinct().size == edit.skus.size &&
                edit.skus.all { it.name.isNotBlank() && it.unit.isNotBlank() &&
                    (it.confirmed || it.amount != null && it.candidateId != null) }
            else -> false
        }
    }
}
