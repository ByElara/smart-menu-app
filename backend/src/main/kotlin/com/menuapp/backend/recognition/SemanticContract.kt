package com.menuapp.backend.recognition

import com.fasterxml.jackson.core.JsonParser
import com.fasterxml.jackson.databind.DeserializationFeature
import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import com.menuapp.backend.menu.ProductDetailsInput
import java.math.BigDecimal
import java.text.Normalizer
import java.util.UUID

internal const val SEMANTIC_CONTRACT = "menu-semantic-v0.1"
internal const val SEMANTIC_PROMPT = "menu-linking-v0.1.4"
internal const val QWEN_MENU_MODEL = "qwen3.7-flash-2026-07-15"

internal data class SemanticRegion(val id: UUID, val ocr: OcrRegion)
internal data class SemanticPage(val number: Int, val width: Int, val height: Int, val regions: List<SemanticRegion>)
internal data class SemanticDish(
    val dish: PairedDish,
    val comboDraft: List<ReviewComboItem> = emptyList(),
    val optionDraft: List<ReviewOptionGroup> = emptyList(),
    val details: ProductDetailsInput? = null,
)
internal data class SemanticOutput(val dishes: List<SemanticDish>, val unassigned: List<UUID>)
internal data class SemanticCall(
    val content: String? = null, val requestId: String? = null, val inputTokens: Int? = null,
    val outputTokens: Int? = null, val error: String? = null,
)
internal data class SemanticRoute(val provider: String, val model: String, val skip: String? = null, val error: String? = null)
internal data class SemanticDiagnostic(val code: String, val fieldPath: String)
internal data class SemanticValidation(val output: SemanticOutput, val diagnostics: List<SemanticDiagnostic>)
internal data class SemanticBatchAudit(
    val number: Int, val regionCount: Int, val candidateCount: Int, val requestId: String?,
    val error: String?, val diagnostics: List<SemanticDiagnostic>,
)
internal data class SemanticResult(
    val status: String, val call: SemanticCall = SemanticCall(), val elapsed: Long? = null,
    val output: SemanticOutput? = null,
    val diagnostic: SemanticDiagnostic? = null,
    val batches: List<SemanticBatchAudit> = emptyList(),
)
internal class SemanticInvalid(val reason: String, val diagnostic: SemanticDiagnostic? = null) : RuntimeException(reason)

internal fun strictSemanticJson(json: ObjectMapper, value: String): JsonNode {
    if (value.isBlank() || value.length > 400_000) throw SemanticInvalid("SEMANTIC_INVALID_JSON")
    return try {
        json.factory.createParser(value).use { parser ->
            parser.enable(JsonParser.Feature.STRICT_DUPLICATE_DETECTION)
            json.readerFor(JsonNode::class.java).with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS).readValue(parser)
        }
    } catch (_: com.fasterxml.jackson.core.JsonProcessingException) {
        throw SemanticInvalid("SEMANTIC_INVALID_JSON")
    }
}

internal class SemanticContract(private val json: ObjectMapper) {
    private val priceRoles = setOf("sale", "weight", "original", "promotion", "add_on")
    private val hints = setOf("fixed", "variant", "measured", "combo", "add_on")
    private val uncertainties = setOf("name_unclear", "price_unclear", "ambiguous_pair", "unit_unclear", "relation_unclear", "other")

    fun validate(content: String, page: SemanticPage, allowed: Set<UUID>): SemanticOutput =
        validate(content, page, allowed, emptyMap(), partial = false).output

    fun validateBatch(content: String, page: SemanticPage, allowed: Set<UUID>, aliases: Map<String, UUID>) =
        validate(content, page, allowed, aliases, partial = true)

    private fun validate(content: String, page: SemanticPage, allowed: Set<UUID>, aliases: Map<String, UUID>,
        partial: Boolean): SemanticValidation {
        val root = Field(strictSemanticJson(json, content), "$").shape("contract_version", "items", "unassigned_region_ids")
        root["contract_version"].enum(setOf(SEMANTIC_CONTRACT))
        val evidence = Evidence(page.regions, allowed, aliases)
        val firstNames = mutableSetOf<Int>()
        val diagnostics = mutableListOf<SemanticDiagnostic>()
        val unmatchedFields = root["unassigned_region_ids"].array(500)
        val items = root["items"].array(180).mapNotNull { item ->
            try {
                val dish = mapDish(item, evidence)
                if (!firstNames.add(dish.dish.regions.first())) item["name_region_ids"].at(0).invalid("REGION_DUPLICATED")
                evidence.commit()
                dish
            } catch (error: SemanticInvalid) {
                if (!partial) throw error
                evidence.discard()
                diagnostics.add(error.diagnostic ?: SemanticDiagnostic(error.reason, item.path))
                null
            }
        }
        val unmatched = mutableSetOf<Int>()
        unmatchedFields.forEach { field ->
            try {
                val index = evidence.index(field)
                if (!unmatched.add(index)) field.invalid("REGION_DUPLICATED")
                if (index in evidence.used) field.invalid("REGION_ALREADY_ASSIGNED")
            } catch (error: SemanticInvalid) {
                if (!partial) throw error
                diagnostics.add(error.diagnostic ?: SemanticDiagnostic(error.reason, field.path))
            }
        }
        val unassigned = page.regions.filterIndexed { i, _ -> i !in evidence.used }.map { it.id }
        return SemanticValidation(SemanticOutput(items, unassigned), diagnostics)
    }

    private fun mapDish(node: Field, evidence: Evidence): SemanticDish {
        val required = arrayOf("name_region_ids", "category_region_id", "sales_hint", "price_candidates",
            "combo_components", "option_groups", "uncertainties")
        node.shape(*(if (node.value.has("product_details")) required + "product_details" else required))
        val names = evidence.refs(node["name_region_ids"], 6)
        if (names.any(evidence::isNonDish)) node["name_region_ids"].invalid("NAME_METADATA")
        val category = evidence.optional(node["category_region_id"])
        val name = evidence.names(names, node["name_region_ids"])
        val rawName = names.joinToString("\n", transform = evidence::raw)
        val hint = node["sales_hint"].enum(hints)
        val priceNodes = node["price_candidates"].array(20)
        val priceKeys = mutableSetOf<Pair<Int, List<Int>>>()
        val prices = priceNodes.flatMap { price ->
            price.shape("region_id", "role", "spec_region_ids")
            val region = price["region_id"]
            val index = evidence.ref(region)
            val specs = evidence.refs(price["spec_region_ids"], 4, allowEmpty = true)
            if (!priceKeys.add(index to specs)) region.invalid("REGION_DUPLICATED")
            val role = price["role"].enum(priceRoles)
            MenuPairing.evidencePrices(index, evidence.raw(index)).ifEmpty { region.invalid("PRICE_EVIDENCE_INVALID") }.map { parsed ->
                if (role == "weight" && parsed.role != "weight") price["role"].invalid("PRICE_EVIDENCE_INVALID")
                val spec = if (specs.isEmpty()) parsed.spec else evidence.names(specs, price["spec_region_ids"])
                parsed.copy(role = if (parsed.role == "sale") role else parsed.role, spec = spec?.take(120),
                    reason = "SEMANTIC_EVIDENCE", specRegions = specs)
            }
        }
        val relations = mutableListOf<PairedRelation>()
        val componentNodes = node["combo_components"].array(30)
        val components = componentNodes.mapNotNull { part ->
            part.shape("name_region_ids", "quantity_region_id", "extra_region_id", "replaces_region_id")
            val partNames = evidence.refs(part["name_region_ids"], 4)
            val quantity = evidence.optional(part["quantity_region_id"])
            val extra = evidence.optional(part["extra_region_id"])
            val replacement = evidence.optional(part["replaces_region_id"])
            val qty = quantity?.let { evidencedQuantity(evidence.raw(it)) }
            val add = extra?.let { evidencedExtra(it, evidence) }
            relations += PairedRelation(if (replacement == null) "combo_component" else "combo_replacement",
                partNames.first(), evidence.label(partNames, quantity, extra, replacement),
                partNames + listOfNotNull(quantity, extra, replacement),
                mapOf("quantity" to qty?.toPlainString(), "extraMinor" to add,
                    "replaces" to replacement?.let(evidence::raw)))
            // Existing review requires the merchant to select the central product and SKU if applicable.
            if (replacement == null) ReviewComboItem(productId = null, quantity = qty, extraMinor = add) else null
        }
        val optionDrafts = node["option_groups"].array(10).mapNotNull { group ->
            group.shape("name_region_ids", "selection_region_ids", "options")
            val groupNames = evidence.refs(group["name_region_ids"], 4)
            val groupName = evidence.names(groupNames, group["name_region_ids"]).take(120)
            val isAddOn = "加料" in groupName
            val selection = evidence.refs(group["selection_region_ids"], 4, allowEmpty = true)
            val rules = selection.joinToString(" ", transform = evidence::raw)
            val limits = selectionLimits(rules)
            relations += PairedRelation("option_group", groupNames.first(), evidence.label(groupNames + selection),
                groupNames + selection, mapOf("required" to limits.required, "minSelect" to limits.min, "maxSelect" to limits.max))
            val options = group["options"].array(30).map { option ->
                option.shape("name_region_ids", "extra_region_id")
                val optionNames = evidence.refs(option["name_region_ids"], 4)
                val extra = evidence.optional(option["extra_region_id"])
                val amount = extra?.let { evidencedExtra(it, evidence) }
                relations += PairedRelation(if (isAddOn) "add_on" else "option", optionNames.first(), evidence.label(optionNames, extra),
                    optionNames + listOfNotNull(extra), mapOf("extraMinor" to amount))
                ReviewOption(evidence.names(optionNames, option["name_region_ids"]).take(120), amount)
            }
            if (limits.min != null && limits.max != null && limits.min >= 0 &&
                limits.max in maxOf(1, limits.min)..options.size && options.isNotEmpty()) {
                ReviewOptionGroup(groupName, limits.min, limits.max, options)
            } else if (isAddOn && selection.isEmpty() && options.isNotEmpty()) {
                // The explicit parent is usable. The merchant can edit the proposed 0–1 selection rule.
                ReviewOptionGroup(groupName, options = options)
            } else null
        }
        if (componentNodes.isNotEmpty() && hint != "combo") node["combo_components"].invalid("RELATION_EVIDENCE_INVALID")
        if (hint == "add_on") {
            val priceRefs = prices.map { it.region }.distinct()
            relations += PairedRelation("add_on", names.first(), evidence.label(names + priceRefs), names + priceRefs)
        }
        val reasons = buildList {
            add("SEMANTIC_EVIDENCE")
            addAll(node["uncertainties"].array(6).map { "SEMANTIC_" + it.enum(uncertainties).uppercase(java.util.Locale.ROOT) })
            if (prices.isEmpty()) add("NO_PRICE")
            if (prices.size > 1) add("MULTIPLE_PRICES")
            if (hint == "measured" && prices.none { it.role == "weight" }) add("SEMANTIC_UNIT_UNCLEAR")
        }.distinct()
        val effectiveHint = if (prices.any { it.role == "weight" } && hint !in setOf("combo", "add_on")) "measured" else hint
        val paired = PairedDish(rawName, name, names, category?.let(evidence::raw), effectiveHint, reasons,
            prices, category, relations)
        val details = node.value.path("product_details").takeIf(JsonNode::isObject)?.let { proposed ->
            fun suggestion(key: String, limit: Int) =
                proposed.path(key).textValue()?.trim()?.takeIf { it.isNotEmpty() && it.length <= limit }
            ProductDetailsInput(suggestion("ingredients", 1000), suggestion("portion", 160))
        }
        return SemanticDish(paired, components, optionDrafts, details)
    }

    private fun evidencedExtra(index: Int, evidence: Evidence): Long? {
        val text = evidence.raw(index)
        if (explicitZero.containsMatchIn(text)) return 0
        return MenuPairing.evidencePrices(index, text).singleOrNull()?.amount
    }

    private data class Limits(val required: Boolean?, val min: Int?, val max: Int?)

    private fun selectionLimits(raw: String): Limits {
        val text = Normalizer.normalize(raw, Normalizer.Form.NFKC)
        val exact = exactCount.find(text)?.groupValues?.get(1)?.toInt()
        val required = when {
            "非必选" in text || "可选" in text -> false
            "必选" in text || exact != null -> true
            else -> null
        }
        val min = minimum.find(text)?.groupValues?.get(1)?.toInt() ?: exact ?: 0.takeIf { required == false }
        val max = maximum.find(text)?.groupValues?.get(1)?.toInt() ?: exact
        return Limits(required, min, max)
    }

    private fun evidencedQuantity(raw: String): BigDecimal? =
        portion.find(raw)?.groupValues?.drop(1)?.firstOrNull(String::isNotEmpty)?.toBigDecimalOrNull()
            ?.takeIf { it.signum() > 0 }

    private class Evidence(private val regions: List<SemanticRegion>, private val allowed: Set<UUID>,
        aliases: Map<String, UUID>) {
        private val tokens = aliases.ifEmpty { regions.associate { it.id.toString() to it.id } }
        private val positions = regions.mapIndexed { i, r -> r.id to i }.toMap()
        private val pending = mutableSetOf<Int>()
        val used = mutableSetOf<Int>()
        fun commit() { used.addAll(pending); pending.clear() }
        fun discard() = pending.clear()
        fun index(node: Field): Int {
            val token = node.text("SEMANTIC_REGION_UNKNOWN")
            val index = positions[tokens[token]] ?: node.invalid("REGION_UNKNOWN", "SEMANTIC_REGION_UNKNOWN")
            if (regions[index].id !in allowed) node.invalid("REGION_UNKNOWN", "SEMANTIC_REGION_UNKNOWN")
            return index
        }
        fun ref(node: Field) = index(node).also { pending.add(it) }
        fun optional(node: Field) = if (node.value.isNull) null else ref(node)
        fun refs(node: Field, limit: Int, allowEmpty: Boolean = false): List<Int> {
            val fields = node.array(limit)
            if (!allowEmpty && fields.isEmpty()) node.invalid("ARRAY_EMPTY")
            val seen = mutableSetOf<Int>()
            return fields.map { field ->
                ref(field).also { if (!seen.add(it)) field.invalid("REGION_DUPLICATED") }
            }
        }
        fun raw(index: Int) = regions[index].ocr.text
        fun isNonDish(index: Int) = MenuPairing.isNonDishMetadata(regions[index].ocr)
        fun names(ids: List<Int>, node: Field) = ids.joinToString(" ") { MenuPairing.evidenceName(raw(it)) }
            .trim().takeIf(String::isNotBlank) ?: node.invalid("NAME_EVIDENCE_INVALID")
        fun label(ids: List<Int>, vararg other: Int?) = (ids + other.filterNotNull()).distinct().joinToString(" · ", transform = ::raw)
    }

    // Audit paths use known field names and array indexes. Unknown keys and values stay out of the audit.
    private class Field(val value: JsonNode, val path: String) {
        private fun member(name: String) = if (path == "$") name else "$path.$name"
        operator fun get(name: String) = Field(value[name], member(name))
        fun at(index: Int) = Field(value[index], "$path[$index]")

        fun shape(vararg fields: String): Field {
            if (!value.isObject) invalid("FIELD_TYPE_INVALID")
            fields.firstOrNull { !value.has(it) }?.let {
                throw SemanticInvalid("SEMANTIC_CONTRACT_INVALID", SemanticDiagnostic("FIELD_MISSING", member(it)))
            }
            if (value.size() != fields.size) invalid("FIELD_EXTRA")
            return this
        }

        fun array(max: Int): List<Field> {
            if (!value.isArray) invalid("ARRAY_EXPECTED")
            if (value.size() > max) invalid("ARRAY_LIMIT_EXCEEDED")
            return (0 until value.size()).map(::at)
        }

        fun text(reason: String = "SEMANTIC_CONTRACT_INVALID") = value.textValue() ?: invalid("FIELD_TYPE_INVALID", reason)
        fun enum(allowed: Set<String>) = text().takeIf { it in allowed } ?: invalid("ENUM_INVALID")
        fun invalid(code: String, reason: String = "SEMANTIC_CONTRACT_INVALID"): Nothing =
            throw SemanticInvalid(reason, SemanticDiagnostic(code, path))
    }

    private companion object {
        val portion = Regex("""(?:[×xX]\s*(\d{1,8}(?:\.\d{1,6})?)|(\d{1,8}(?:\.\d{1,6})?)\s*(?:份|个|只|碗|人|串|例))""")
        val explicitZero = Regex("""不加价|免费|无加价""")
        val exactCount = Regex("""(?<!非)必选\s*(\d{1,2})\s*(?:项|种)""")
        val minimum = Regex("""(?:至少|最少)\s*(\d{1,2})""")
        val maximum = Regex("""(?:最多|限选)\s*(\d{1,2})""")

    }
}
