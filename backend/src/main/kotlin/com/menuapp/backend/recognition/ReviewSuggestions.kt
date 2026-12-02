package com.menuapp.backend.recognition

import com.fasterxml.jackson.databind.JsonNode
import com.menuapp.backend.menu.ProductDetailsInput
import java.util.UUID

internal object ReviewSuggestions {
    private val cupSize = Regex("大杯|中杯|小杯")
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

    fun prefill(edit: ReviewEdit, hint: String, reasons: List<String>, candidates: List<JsonNode>): ReviewEdit {
        val details = details(edit.name, edit.details)
        if (edit.mode == "variant") {
            return edit.copy(details = details, skus = edit.skus.map { sku ->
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
                edit.skus.all { it.name.isNotBlank() && it.amount != null && it.unit.isNotBlank() &&
                    (it.confirmed || it.candidateId != null) }
            else -> false
        }
    }
}
