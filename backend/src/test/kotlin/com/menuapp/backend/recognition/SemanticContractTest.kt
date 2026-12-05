package com.menuapp.backend.recognition

import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import com.fasterxml.jackson.databind.node.ObjectNode
import com.menuapp.backend.menu.MenuScope
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.springframework.boot.test.system.CapturedOutput
import org.springframework.boot.test.system.OutputCaptureExtension
import org.springframework.core.io.ByteArrayResource
import org.springframework.mock.env.MockEnvironment
import org.junit.jupiter.api.extension.ExtendWith
import java.io.IOException
import java.net.http.HttpRequest
import java.nio.ByteBuffer
import java.time.Duration
import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.concurrent.Flow
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

@ExtendWith(OutputCaptureExtension::class)
internal class SemanticContractTest {
    private val json = jacksonObjectMapper()
    private val parser = SemanticContract(json)
    private val box = listOf(OcrPoint(.1,.2), OcrPoint(.2,.2), OcrPoint(.2,.25), OcrPoint(.1,.25))
    private val texts = listOf("红烧排骨", "38元/份", "凉拌黄瓜", "12元/份", "手工饺子", "小份", "18元/份",
        "大份", "28元/份", "酸菜鱼", "32元/斤", "无价菜", "38", "两人套餐", "88元/套", "红烧排骨 2份",
        "黄瓜替换", "不加价", "锅底", "必选1项", "清汤", "番茄", "加8元", "加料", "可选最多2项",
        "虾滑", "加18元", "豆腐", "演示标题", "热菜")
    private val regions = texts.mapIndexed { i, text -> SemanticRegion(UUID.randomUUID(),
        OcrRegion(text, box, .97, i+1, box)) }
    private val page = SemanticPage(1, 800, 600, regions)
    private val allowed = regions.map { it.id }.toSet()
    private fun id(i: Int) = regions[i-1].id.toString()
    private fun ids(vararg i: Int) = i.map(::id)

    @Test
    fun ordinaryDoubleColumnVariantWeightAndUnpricedCandidates() {
        val response = document(listOf(
            dish(1, prices = listOf(price(2)), category = id(30)), dish(3, prices = listOf(price(4))),
            dish(5, "variant", listOf(price(7, specs = ids(6)), price(9, specs = ids(8)))),
            dish(10, "measured", listOf(price(11, "weight"))),
            dish(12, prices = emptyList()), dish(14, "combo", listOf(price(15), price(13)), uncertain = listOf("price_unclear")),
        ), ids(29))
        val result = parser.validate(response, page, allowed)
        val dishes = result.dishes.map { it.dish }.associateBy { it.name }
        assertEquals(3800L, dishes.getValue("红烧排骨").prices.single().amount)
        assertEquals("热菜", dishes.getValue("红烧排骨").category)
        assertEquals(1200L, dishes.getValue("凉拌黄瓜").prices.single().amount)
        assertEquals(listOf("小份" to 1800L, "大份" to 2800L),
            dishes.getValue("手工饺子").prices.map { it.spec to it.amount })
        val fish = dishes.getValue("酸菜鱼")
        assertEquals("measured", fish.hint)
        assertEquals("weight", fish.prices.single().role)
        assertEquals(3200L, fish.prices.single().amount)
        assertEquals("斤", fish.prices.single().unit)
        assertTrue(dishes.getValue("无价菜").prices.isEmpty())
        assertNull(dishes.getValue("两人套餐").prices.last().amount)
        assertTrue("SEMANTIC_PRICE_UNCLEAR" in dishes.getValue("两人套餐").reasons)
        assertTrue(regions[28].id in result.unassigned)
    }

    @Test
    fun relationEvidenceMapsComboReplacementsRequiredOptionsAndUnknownExtra() {
        val result = parser.validate(document(listOf(dish(14, "combo", listOf(price(15)),
            parts = listOf(part(16, 16, 18, null), part(17, null, null, 16)),
            options = listOf(group(19, 20, listOf(option(21, 18), option(22, 23))),
                group(24,25,listOf(option(26,27), option(28,null))))))), page, allowed)
        val item = result.dishes.single()
        assertTrue(item.comboDraft.all { it.productId == null && it.skuId == null })
        assertEquals(2, item.comboDraft.first().quantity?.toInt())
        assertEquals(0L, item.comboDraft.first().extraMinor)
        assertEquals(1, item.comboDraft.size)
        assertEquals("红烧排骨 2份", item.dish.relations.first { it.kind == "combo_replacement" }.details["replaces"])
        val soup = item.optionDraft.first()
        assertEquals(1, soup.minSelect)
        assertEquals(1, soup.maxSelect)
        assertEquals(listOf(0L,800L), soup.options.map { it.extraMinor })
        val extras = item.optionDraft.last()
        assertEquals(listOf(1800L,null), extras.options.map { it.extraMinor })
        assertEquals(0, extras.minSelect)
        assertEquals(2, extras.maxSelect)
        assertEquals(2, item.dish.relations.count { it.kind == "add_on" })
    }

    @Test
    fun invalidJsonUnapprovedAndForeignIDsAreRejected() {
        val valid = document(listOf(dish(1, prices = listOf(price(2)))))
        val invalid = listOf("{", valid + " {}", valid.replace("\"items\":", "\"items\":[],\"items\":"))
        invalid.forEach { assertEquals("SEMANTIC_INVALID_JSON", failure(it)) }
        assertEquals("SEMANTIC_REGION_UNKNOWN", failure(valid.replace(id(2), UUID.randomUUID().toString())))
        assertEquals("SEMANTIC_REGION_UNKNOWN", assertThrows(SemanticInvalid::class.java) {
            parser.validate(valid, page, allowed - regions[1].id)
        }.reason)
        assertEquals("SEMANTIC_CONTRACT_INVALID", failure(valid.replace("\"role\":\"sale\"", "\"role\":12")))
        assertEquals("SEMANTIC_CONTRACT_INVALID", failure(valid.replace("\"role\":\"sale\"", "\"role\":\"sale\",\"amount_minor\":1")))
        assertEquals("SEMANTIC_CONTRACT_INVALID", failure(valid.replace(id(2), id(30))))
        assertEquals("SEMANTIC_CONTRACT_INVALID", failure(document(listOf(dish(1, prices = listOf(price(2,"weight")))))))
        assertEquals("SEMANTIC_CONTRACT_INVALID", failure(document(listOf(dish(1)), ids(1))))
    }

    @Test
    fun diagnosticsLocateMissingNullAndExtraFieldsWithoutEchoingUnknownKeys() {
        val wire = document(listOf(dish(1, prices = listOf(price(2))), dish(12)))
        assertEquals(2, parser.validate(wire, page, allowed).dishes.size)
        assertDiagnostic("FIELD_MISSING", "items[0].combo_components", editItem(wire) { remove("combo_components") })
        for (field in listOf("combo_components", "option_groups", "uncertainties")) {
            assertDiagnostic("ARRAY_EXPECTED", "items[0].$field", editItem(wire) { putNull(field) })
        }
        val error = assertDiagnostic("FIELD_EXTRA", "items[0]", editItem(wire) { put("private-key-like-text", "private-value") })
        assertFalse(error.diagnostic.toString().contains("private"))
        assertDiagnostic("ENUM_INVALID", "items[0].sales_hint", editItem(wire) { put("sales_hint", "unsupported") })
        assertDiagnostic("FIELD_TYPE_INVALID", "items[0].sales_hint", editItem(wire) { put("sales_hint", 123) })
    }

    @Test
    fun diagnosticsLocateRegionConflictsPricesAndRelations() {
        val dishWithCategory = dish(1, prices = listOf(price(2)), category = id(30))
        assertDiagnostic("REGION_ALREADY_ASSIGNED", "unassigned_region_ids[1]", document(listOf(dishWithCategory), ids(29, 30)))
        assertDiagnostic("REGION_DUPLICATED", "unassigned_region_ids[1]", document(listOf(dishWithCategory), ids(29, 29)))
        val wire = document(listOf(dishWithCategory))
        assertDiagnostic("REGION_UNKNOWN", "items[0].price_candidates[0].region_id",
            wire.replace(id(2), UUID.randomUUID().toString()), "SEMANTIC_REGION_UNKNOWN")
        assertDiagnostic("PRICE_EVIDENCE_INVALID", "items[0].price_candidates[0].region_id", wire.replace(id(2), id(30)))
        assertDiagnostic("RELATION_EVIDENCE_INVALID", "items[0].combo_components",
            document(listOf(dish(1, parts = listOf(part(16, null, null, null))))))
    }

    @Test
    fun batchKeepsValidDishesAndLeavesRejectedEvidenceUnassigned() {
        val metadata = SemanticRegion(UUID.randomUUID(), OcrRegion("14:32", box))
        val batchPage = page.copy(regions = regions + metadata)
        val aliases = mapOf("r1" to regions[0].id, "r2" to regions[1].id, "r3" to regions[2].id,
            "r4" to regions[3].id, "r5" to metadata.id)
        val wire = document(listOf(dish(1, prices = listOf(price(2))),
            dish(3, prices = listOf(price(3))), dish(3, prices = listOf(price(4))), dish(12)))
            .replace(id(1), "r1").replace(id(2), "r2").replace(id(3), "r3").replace(id(4), "r4")
            .replace(id(12), "r5")
        val result = parser.validateBatch(wire, batchPage, aliases.values.toSet(), aliases)
        assertEquals(listOf("红烧排骨", "凉拌黄瓜"), result.output.dishes.map { it.dish.name })
        assertEquals(listOf("PRICE_EVIDENCE_INVALID", "NAME_METADATA"), result.diagnostics.map { it.code })
        assertTrue(metadata.id in result.output.unassigned)
        assertFalse(regions[2].id in result.output.unassigned)
    }

    @Test
    fun optionalCatalogDetailsDoNotChangePriceEvidence() {
        val wire = document(listOf(dish(1, prices = listOf(price(2)))))
        val enriched = editItem(wire) {
            putObject("product_details").put("ingredients", "排骨").put("portion", "约 300 克")
        }
        val result = parser.validate(enriched, page, allowed).dishes.single()
        assertEquals("排骨", result.details?.ingredients)
        assertEquals("约 300 克", result.details?.portion)
        assertEquals(3800L, result.dish.prices.single().amount)
    }

    @Test
    fun qwenBatchesKeepPageCoordinatesAndPreserveResultsWhenOneBatchFails() {
        val mixed = regions + (31..63).map { number ->
            val polygon = box.map { it.copy(y = it.y + .3) }
            SemanticRegion(UUID.randomUUID(), OcrRegion("合成菜", polygon, readingOrder = number))
        }
        val semantic = RecognitionSemantic(json, MockEnvironment())
        val seen = mutableListOf<String>()
        val result = semantic.runBatches(page.copy(regions = mixed), mixed, { true }) { input ->
            val batch = json.valueToTree<com.fasterxml.jackson.databind.JsonNode>(input).path("regions")
            val batchIds = batch.map { it.path("id").asText() }
            seen.addAll(batchIds)
            if ("r1" !in batchIds) return@runBatches SemanticCall(error = "SEMANTIC_TIMEOUT")
            SemanticCall(document(listOf(dish(1, prices = listOf(price(2)))))
                .replace(id(1), "r1").replace(id(2), "r2"), "test-request")
        }
        assertEquals(mixed.size, seen.distinct().size)
        assertEquals(listOf("r1", "r2"), seen.take(2))
        assertEquals("SEMANTIC_PARTIAL", result.call.error)
        assertEquals(listOf("红烧排骨"), result.output!!.dishes.map { it.dish.name })
        assertEquals(3800L, result.output.dishes.single().dish.prices.single().amount)
        assertEquals(listOf(null, "SEMANTIC_TIMEOUT"), result.batches.map { it.error })
        assertEquals(mixed.size - 2, result.output.unassigned.size)
    }

    @Test
    fun promptDefinesRequiredEmptyAndNullFieldsAndProvidesCompleteExamples() {
        val input = RecognitionSemantic.outbound(page, regions.take(2))
        provider { request ->
            val prompt = json.readTree(captureBody(request))["messages"][0]["content"].asText()
            listOf("全部七个字段", "禁止省略字段或返回额外字段", "无内容时填 []", "缺失时明确填 null",
                "菜单标题、商家名称、页面标题不得作为菜品", "分类标题只作为 category_region_id 的证据",
                "套餐或加料关系的区域不得列入 unassigned_region_ids").forEach { assertTrue(prompt.contains(it), it) }
            val example = json.readTree(prompt.substring(prompt.indexOf("\n{") + 1))
            assertEquals(SEMANTIC_CONTRACT, example["contract_version"].asText())
            val items = example["items"].toList()
            val fields = setOf("name_region_ids", "category_region_id", "sales_hint", "price_candidates",
                "combo_components", "option_groups", "uncertainties")
            items.forEach {
                assertEquals(fields, it.fieldNames().asSequence().toSet())
                assertTrue((fields - setOf("sales_hint", "category_region_id")).all { key -> it[key].isArray })
            }
            assertEquals(listOf("fixed", "fixed", "variant", "combo"), items.map { it["sales_hint"].asText() })
            assertTrue(items[0]["category_region_id"].isNull)
            assertTrue(items[0]["price_candidates"].single()["spec_region_ids"].isEmpty)
            assertTrue(items[1]["price_candidates"].isEmpty)
            assertEquals(2, items[2]["price_candidates"].size())
            assertTrue(items[3]["combo_components"].single()["replaces_region_id"].isNull)
            assertTrue(items[3]["option_groups"].single()["options"][1]["extra_region_id"].isNull)
            SemanticHttpResponse(400, "")
        }.infer(input)
    }

    @Test
    fun requestUsesFixedModelTextOnlyJsonObjectAndMapsUsage() {
        var requestCount = 0
        val sample = regions.take(2)
        val input = RecognitionSemantic.outbound(page, sample)
        val valid = document(listOf(dish(1, prices = listOf(price(2)))))
        val result = provider { request ->
            requestCount++
            assertEquals("Bearer local-junit-secret", request.headers().firstValue("Authorization").orElseThrow())
            val payload = captureBody(request)
            val body = json.readTree(payload)
            assertEquals(QWEN_MENU_MODEL, body.path("model").asText())
            assertEquals("json_object", body.path("response_format").path("type").asText())
            assertTrue(body.path("messages").path(0).path("content").asText().contains("JSON"))
            assertFalse(body.path("enable_thinking").asBoolean())
            val wire = json.readTree(body.path("messages").path(1).path("content").asText())
            assertEquals(setOf("contract_version","page","regions"), wire.fieldNames().asSequence().toSet())
            assertEquals(setOf("id","text","reading_order","preview_polygon","confidence"),
                wire.path("regions").path(0).fieldNames().asSequence().toSet())
            assertFalse(payload.contains("local-junit-secret"))
            SemanticHttpResponse(200, json.writeValueAsString(mapOf("id" to "test-response",
                "choices" to listOf(mapOf("finish_reason" to "stop", "message" to mapOf("content" to valid))),
                "usage" to mapOf("prompt_tokens" to 320, "completion_tokens" to 160))))
        }.infer(input)
        assertEquals(1, requestCount)
        assertEquals("test-response", result.requestId)
        assertEquals(320, result.inputTokens)
        assertEquals(160, result.outputTokens)
        assertNull(result.error)
        assertEquals(1, parser.validate(result.content.orEmpty(), page, sample.map { it.id }.toSet()).dishes.size)
    }

    @Test
    fun httpTimeoutAndUnsanitizedErrorAreReducedToSafeCodes(output: CapturedOutput) {
        var count = 0
        val input = RecognitionSemantic.outbound(page, regions.take(2))
        val errors = listOf(
            (provider { count++; throw TimeoutException("local-junit-secret") }.infer(input)) to "SEMANTIC_TIMEOUT",
            (provider { count++; throw IOException("local-junit-secret") }.infer(input)) to "SEMANTIC_HTTP_ERROR",
            (provider { count++; SemanticHttpResponse(401,"local-junit-secret", "local-junit-secret") }.infer(input)) to "SEMANTIC_HTTP_401",
            (provider { count++; SemanticHttpResponse(200,"local-junit-secret") }.infer(input)) to "SEMANTIC_INVALID_ENVELOPE",
        )
        errors.forEach { (record, code) ->
            assertEquals(code, record.error)
            assertNull(record.requestId)
            assertNull(record.content)
        }
        val transportErrors = listOf(
            java.net.http.HttpTimeoutException("local-junit-secret") to "SEMANTIC_TIMEOUT",
            javax.net.ssl.SSLHandshakeException("local-junit-secret") to "SEMANTIC_TLS_ERROR",
            java.net.UnknownHostException("local-junit-secret") to "SEMANTIC_DNS_ERROR",
            java.net.ConnectException("local-junit-secret") to "SEMANTIC_CONNECT_ERROR",
        )
        transportErrors.forEach { (cause, code) ->
            val record = provider { throw java.util.concurrent.ExecutionException(cause) }.infer(input)
            assertEquals(code, record.error)
            assertNull(record.requestId)
            assertNull(record.content)
        }
        val overloaded = provider { SemanticHttpResponse(429, "local-junit-secret", "test-request-id") }.infer(input)
        assertEquals("SEMANTIC_HTTP_429", overloaded.error)
        assertEquals("test-request-id", overloaded.requestId)
        assertNull(overloaded.content)
        assertEquals(4, count)
        assertFalse(output.all.contains("local-junit-secret"))
        assertNull(QwenSemanticProvider.endpoint("https://dashscope.aliyuncs.com.evil.invalid/compatible-mode/v1"))
        assertNull(QwenSemanticProvider.endpoint("https://dashscope.aliyuncs.com/compatible-mode/v1?token=test"))
        assertNotNull(QwenSemanticProvider.endpoint("https://workspace.cn-beijing.maas.aliyuncs.com/compatible-mode/v1"))
    }

    @Test
    fun liveRouteRequiresOptInConfiguredWorkspaceApprovedHashAndActualPaddle() {
        val hash = "1".repeat(64)
        val task = UUID.randomUUID()
        val page = UUID.randomUUID()
        val claim = UUID.randomUUID()
        val scope = MenuScope(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID())
        val image = OcrImage(UUID.randomUUID(), hash, "image/png", 5, 5, 1, ByteArrayResource(byteArrayOf(1)))
        val work = RecognitionPageWork(task, page, scope, claim, OcrRequest(task, page, 1, claim, 1, image), "local", 1)
        val real = OcrIdentity("paddleocr-local", "test", "actual")
        val environment = MockEnvironment()
        assertEquals("disabled", RecognitionSemantic(json, environment).route(work, real).skip)
        environment.setProperty("MENU_SEMANTIC_ENABLED", "true")
        assertEquals("SEMANTIC_NOT_CONFIGURED", RecognitionSemantic(json, environment).route(work, real).error)
        environment.setProperty("DASHSCOPE_BASE_URL", "https://dashscope.aliyuncs.com/compatible-mode/v1")
        environment.setProperty("DASHSCOPE_API_KEY", "synthetic-route-fixture")
        assertEquals("SEMANTIC_TEXT_UNAPPROVED", RecognitionSemantic(json, environment).route(work, real).error)
        environment.setProperty("MENU_SEMANTIC_ALLOWED_SHA256", hash)
        val semantic = RecognitionSemantic(json, environment)
        assertEquals("SEMANTIC_PADDLE_REQUIRED", semantic.route(work, OcrIdentity("fixture","test","fixture")).error)
        assertEquals(SemanticRoute("qwen", QWEN_MENU_MODEL), semantic.route(work, real))
    }

    private fun provider(exchange: (HttpRequest) -> SemanticHttpResponse) = QwenSemanticProvider(json,
        requireNotNull(QwenSemanticProvider.endpoint("https://dashscope.aliyuncs.com/compatible-mode/v1")),
        "local-junit-secret", QWEN_MENU_MODEL, Duration.ofSeconds(2), 3500, exchange)

    private fun captureBody(req: HttpRequest): String {
        val done = CompletableFuture<String>()
        val out = java.io.ByteArrayOutputStream()
        req.bodyPublisher().orElseThrow().subscribe(object : Flow.Subscriber<ByteBuffer> {
            override fun onSubscribe(subscription: Flow.Subscription) = subscription.request(Long.MAX_VALUE)
            override fun onNext(item: ByteBuffer) {
                val data = ByteArray(item.remaining())
                item.get(data)
                out.write(data)
            }
            override fun onError(throwable: Throwable) { done.completeExceptionally(throwable) }
            override fun onComplete() { done.complete(out.toString(Charsets.UTF_8)) }
        })
        return done.get(2, TimeUnit.SECONDS)
    }

    private fun failure(text: String) = assertThrows(SemanticInvalid::class.java) { parser.validate(text, page, allowed) }.reason
    private fun assertDiagnostic(code: String, path: String, wire: String, legacyCode: String = "SEMANTIC_CONTRACT_INVALID"): SemanticInvalid {
        val error = assertThrows(SemanticInvalid::class.java) { parser.validate(wire, page, allowed) }
        assertEquals(legacyCode, error.reason)
        assertEquals(SemanticDiagnostic(code, path), error.diagnostic)
        return error
    }

    private fun editItem(wire: String, edit: ObjectNode.() -> Unit): String {
        val root = json.readTree(wire)
        (root["items"][0] as ObjectNode).edit()
        return root.toString()
    }
    private fun document(items: List<Any>, unmatched: List<String> = emptyList()) = json.writeValueAsString(mapOf(
        "contract_version" to SEMANTIC_CONTRACT, "items" to items, "unassigned_region_ids" to unmatched))
    private fun dish(name: Int, mode: String = "fixed", prices: List<Any> = emptyList(), category: String? = null,
        parts: List<Any> = emptyList(), options: List<Any> = emptyList(), uncertain: List<String> = emptyList()
    ) = mapOf("name_region_ids" to ids(name), "category_region_id" to category, "sales_hint" to mode,
        "price_candidates" to prices, "combo_components" to parts, "option_groups" to options, "uncertainties" to uncertain)
    private fun price(region: Int, role: String = "sale", specs: List<String> = emptyList()) =
        mapOf("region_id" to id(region), "role" to role, "spec_region_ids" to specs)
    private fun part(region: Int, qty: Int?, extra: Int?, replaces: Int?) = mapOf("name_region_ids" to ids(region),
        "quantity_region_id" to qty?.let(::id), "extra_region_id" to extra?.let(::id), "replaces_region_id" to replaces?.let(::id))
    private fun group(region: Int, rules: Int, options: List<Any>) =
        mapOf("name_region_ids" to ids(region), "selection_region_ids" to ids(rules), "options" to options)
    private fun option(region: Int, extra: Int?) = mapOf("name_region_ids" to ids(region), "extra_region_id" to extra?.let(::id))
}
