package com.menuapp.backend.menu

import com.menuapp.backend.imageimport.ImportIntent
import com.menuapp.backend.imageimport.ImportManifest
import com.menuapp.backend.imageimport.ImportPageInput
import com.menuapp.backend.recognition.*
import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.databind.node.ObjectNode
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.mock.env.MockEnvironment
import org.springframework.test.context.ActiveProfiles
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request
import org.springframework.http.HttpMethod
import java.nio.file.Files
import java.nio.file.Path
import java.util.UUID
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import java.math.BigDecimal
import java.time.Instant
import java.time.OffsetDateTime
import java.util.HexFormat
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import javax.imageio.ImageIO

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("local-menu")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@EnabledIfEnvironmentVariable(named = "MENU_CENTRAL_TEST_DB_URL",
    matches = """jdbc:postgresql://127\.0\.0\.1:(?:55432|55441)/menu_central_it_[a-z0-9_]+""")
internal class MenuIntegrationTest @Autowired constructor(
    private val http: MockMvc, private val db: JdbcTemplate, private val json: ObjectMapper,
    private val repo: MenuRepository,
    private val recognition: RecognitionTasks,
    private val retention: RecognitionRetention,
) {
    private lateinit var fixture: JsonNode
    private val cases get() = fixture["cases"]
    private val entities get() = fixture["entities"]

    @BeforeAll
    fun loadFixtures() {
        val source = Files.readString(Path.of("../docs/data/menu-schema-v1.0-examples.json"))
        fixture = json.readTree(uuidPattern.replace(source) { id(it.value).toString() })
        val menu = entities["MasterMenu"].single()["id"].asText()
        val binding = entities["PlatformStoreBinding"].single()["id"].asText()
        val tableNames = linkedMapOf(
            "Merchant" to "merchant", "TenantUser" to "tenant_user", "Store" to "store",
            "MasterMenu" to "master_menu", "MenuCategory" to "menu_category",
            "SourceAsset" to "source_asset", "RecognitionTask" to "recognition_task",
            "RecognitionPage" to "recognition_page", "RecognitionRegion" to "recognition_region",
            "Product" to "product", "ProductSKU" to "product_sku",
            "RecognitionPriceCandidate" to "recognition_price_candidate", "ReferencePrice" to "reference_price",
            "SaleRule" to "sale_rule", "CorrectionRecord" to "correction_record", "MenuRevision" to "menu_revision",
            "PlatformConnection" to "platform_connection", "PlatformStoreBinding" to "platform_store_binding",
            "PlatformMenuConfig" to "platform_menu_config", "PlatformCategoryMapping" to "platform_category_mapping",
            "PlatformProductConfig" to "platform_product_config", "PlatformSKUConfig" to "platform_sku_config",
            "PublishBatch" to "publish_batch", "PublishItem" to "publish_item",
            "PublishAttempt" to "publish_attempt", "PublishResult" to "publish_result",
        )
        tableNames.forEach { (entity, table) ->
            entities[entity].forEach { row ->
                val values = row.deepCopy<ObjectNode>()
                when (entity) {
                    "MasterMenu" -> values.put("state", "draft").putNull("saved_revision_id")
                    "RecognitionTask" -> values.put("creates_menu", false)
                    "ProductSKU" -> values.put("implicit_default", false)
                    "SourceAsset" -> values.put("object_key", "integration/$merchant/${row["object_key"].asText()}").put("retained_recognition_evidence", false)
                    "PlatformCategoryMapping", "PublishBatch" -> values.put("menu_id", menu)
                    "PlatformProductConfig" -> values.put("menu_id", menu).put("binding_id", binding)
                    "PlatformSKUConfig" -> values.put("product_id", record("PlatformProductConfig", row["platform_product_id"].asText())["product_id"].asText())
                    "PublishItem" -> values.put("config_id", record("PublishBatch", row["batch_id"].asText())["config_id"].asText())
                }
                db.update("INSERT INTO $table SELECT (jsonb_populate_record(NULL::$table, CAST(? AS jsonb))).*", values.toString())
            }
        }
        val saved = entities["MasterMenu"].single()
        db.update("UPDATE master_menu SET state='saved',saved_revision_id=? WHERE id=?",
            UUID.fromString(saved["saved_revision_id"].asText()), UUID.fromString(menu))
        db.update("INSERT INTO merchant(id,name) VALUES (?, 'Integration merchant 2')", otherMerchant)
        db.update("INSERT INTO tenant_user(id,merchant_id,identity_id,role) VALUES (?,?,?,'owner')", otherActor, otherMerchant, UUID.randomUUID())
        db.update("INSERT INTO tenant_user(id,merchant_id,identity_id,role) VALUES (?,?,?,'reader')", readerActor, merchant, UUID.randomUUID())
        db.update("INSERT INTO store(id,merchant_id,name) VALUES (?,?,'Same merchant second store'), (?,?,'Other merchant store')",
            secondStore, merchant, otherStore, otherMerchant)
        db.update("INSERT INTO master_menu(id,merchant_id,store_id,name) VALUES (?,?,?,'Second menu'),(?,?,?,'Other menu')",
            secondMenu, merchant, secondStore, otherMenu, otherMerchant, otherStore)
    }

    @Test
    fun `category create list reorder rename archive keeps product association`() {
        val category = call("POST", "/categories", mapOf("name" to "当季家常菜"), 201)
        val id = category["id"].asText()
        call("POST", "/categories", mapOf("name" to "菜品分类第二组", "sortOrder" to 44), 201)
        val edited = call("PUT", "/categories/$id", mapOf("name" to "家常菜", "sortOrder" to 1, "expectedVersion" to 1))
        assertEquals(2, edited["version"].asInt())
        val ordered = call("GET", "/categories").map { it["id"].asText() }
        assertTrue(ordered.indexOf(id) in 1 until ordered.lastIndex)
        val product = create(ProductInput("家常青菜", UUID.fromString(id), amountMinor = 1500, billingUnit = "份"))
        assertEquals(id, product["product"]["category_id"].asText())
        call("POST", "/categories/$id/archive", ArchiveInput(2))
        assertFalse(call("GET", "/categories").any { it["id"].asText() == id })
        assertTrue(call("GET", "/categories?includeArchived=true").any { it["id"].asText() == id })
        assertEquals(id, call("GET", "/products/${product["product"]["id"].asText()}")["product"]["category_id"].asText())
        call("POST", "/products", ProductInput("误选归档分类", UUID.fromString(id)), 400)
    }

    @Test
    fun `fixed product create search query edit version conflict and explicit zero`() {
        val fixturePrice = priceFor(root(1), null)["amount_minor"].asLong()
        val product = create(ProductInput("番茄蛋测试", description = "少油", billingUnit = "份", amountMinor = fixturePrice))
        val id = product["product"]["id"].asText()
        assertEquals(fixturePrice, product["reference_prices"].single()["amount_minor"].asLong())
        assertTrue(product["price_blockers"].isEmpty)
        assertEquals("番茄蛋测试", call("GET", "/products/$id")["product"]["name"].asText())
        assertEquals(1, search("番茄蛋测试")["products"].size())
        val edited = call("PUT", "/products/$id",
            ProductInput("番茄蛋已修改", description = "加葱", billingUnit = "个", amountMinor = 0, expectedVersion = 1))
        assertEquals(0L, edited["reference_prices"].single()["amount_minor"].asLong())
        assertEquals("confirmed", edited["reference_prices"].single()["status"].asText())
        assertEquals("加葱", edited["product"]["description"].asText())
        val priceHistory = db.queryForList("SELECT after_value->>'amount_minor' FROM correction_record WHERE product_id=? ORDER BY created_at",
            String::class.java, UUID.fromString(id))
        assertEquals(listOf(fixturePrice.toString(), "0"), priceHistory)
        call("PUT", "/products/$id", ProductInput("过时修改", expectedVersion = 1), 409)
        call("POST", "/products", """{"name":"小数分","amountMinor":1.5,"billingUnit":"份"}""", 400)
    }

    @Test
    fun `multiple SKUs keep independent prices edit names and disable without deleting`() {
        val specs = entities["ProductSKU"].filter { it["product_id"].asText() == root(2) }.map {
            SkuInput(name = it["name"].asText(), billingUnit = it["billing_unit"].asText(),
                amountMinor = priceFor(root(2), it["id"].asText())["amount_minor"].asLong())
        }
        val created = create(ProductInput("南瓜饭", mode = "variant", skus = specs))
        val id = created["product"]["id"].asText()
        assertEquals("active", created["product"]["state"].asText())
        assertEquals(specs.map { it.amountMinor }.toSet(), created["reference_prices"].map { it["amount_minor"].asLong() }.toSet())
        val updatedInputs = specs.mapIndexed { index, sku ->
            val previous = created["skus"].first { it["name"].asText() == sku.name }
            sku.copy(id = UUID.fromString(previous["id"].asText()), name = specs[1 - index].name,
                amountMinor = sku.amountMinor!! + 300, active = index == 0)
        }
        val changed = call("PUT", "/products/$id", ProductInput("南瓜饭", mode = "variant", skus = updatedInputs, expectedVersion = 1))
        assertEquals(created["skus"].map { it["id"].asText() }.toSet(), changed["skus"].map { it["id"].asText() }.toSet())
        assertEquals(1, changed["skus"].count { it["active"].asBoolean() })
        updatedInputs.forEach { sku ->
            assertEquals(sku.name, changed["skus"].first { it["id"].asText() == sku.id.toString() }["name"].asText())
            assertEquals(sku.amountMinor, changed["reference_prices"].first { it["sku_id"].asText() == sku.id.toString() }["amount_minor"].asLong())
        }
    }

    @Test
    fun `missing pending and confirmed price are distinct and invalid states block publish`() {
        val source = record("Product", root(6))
        assertTrue(priceFor(root(6), null)["amount_minor"].isNull)
        val draft = create(ProductInput(source["name"].asText() + "测试", description = "保留描述", saveAsDraft = true))
        val id = draft["product"]["id"].asText()
        assertEquals("draft", draft["product"]["state"].asText())
        assertEquals("保留描述", draft["product"]["description"].asText())
        assertTrue(draft["reference_prices"].single()["amount_minor"].isNull)
        assertEquals("missing", draft["reference_prices"].single()["status"].asText())
        assertEquals(setOf("PRODUCT_NOT_ACTIVE", "CONFIRMED_PRICE_REQUIRED"), draft["price_blockers"].map(JsonNode::asText).toSet())
        val pending = call("PUT", "/products/$id",
            ProductInput("保留待确认", billingUnit = "份", amountMinor = 1900, saveAsDraft = true, expectedVersion = 1))
        assertEquals("pending", pending["reference_prices"].single()["status"].asText())
        assertEquals(1900, pending["reference_prices"].single()["amount_minor"].asInt())
        assertTrue(pending["price_blockers"].any { it.asText() == "CONFIRMED_PRICE_REQUIRED" })
        val blocked = create(ProductInput("菜单待补充"))
        assertEquals("incomplete", blocked["product"]["state"].asText())
        assertTrue(blocked["price_blockers"].any { it.asText() == "CONFIRMED_PRICE_REQUIRED" })
    }

    @Test
    fun `pending SKU inputs persist outside formal SKUs and only become formal on confirmation`() {
        val pending = create(ProductInput("规格草稿测试", mode = "variant",
            skus = listOf(SkuInput(name = "小份", billingUnit = "份"), SkuInput(name = "大份", billingUnit = "份", amountMinor = 4200)),
            saveAsDraft = true))
        val id = pending["product"]["id"].asText()
        assertTrue(pending["skus"].isEmpty)
        assertEquals(2, call("GET", "/products/$id")["draft_skus"].size())
        val completed = call("PUT", "/products/$id", ProductInput("规格草稿测试", mode = "variant", expectedVersion = 1,
            skus = listOf(SkuInput(name = "小份", billingUnit = "份", amountMinor = 3000), SkuInput(name = "大份", billingUnit = "份", amountMinor = 4200))))
        assertEquals("active", completed["product"]["state"].asText())
        assertEquals(2, completed["skus"].size())
        assertTrue(completed["draft_skus"].isNull)
    }

    @Test
    fun `recognition candidates remain separate immutable sources with no automatic promotion`() {
        val id = root(7)
        val seeded = call("GET", "/products/$id/price-candidates")
        assertEquals(2, seeded.size())
        val first = seeded.first()
        repo.appendCandidate(MenuScope(merchant, store, menu, actor), UUID.fromString(id), RecognitionCandidateInput(
            UUID.fromString(first["price_region_id"].asText()), UUID.fromString(first["name_region_id"].asText()),
            first["raw_text"].asText(), null, null, null))
        val candidates = call("GET", "/products/$id/price-candidates")
        assertEquals(3, candidates.size())
        assertTrue(candidates.any { it["amount_minor"].isNull })
        val product = call("GET", "/products/$id")
        assertTrue(product["skus"].isEmpty)
        assertFalse(product["reference_prices"].any { it["status"].asText() == "confirmed" })
    }

    @Test
    fun `archive warns for observed on sale and preserves configuration SKU and full publish history`() {
        val platform = record("PlatformProductConfig", root(8))
        val id = platform["product_id"].asText()
        val before = db.queryForObject("""SELECT jsonb_build_object('product',to_jsonb(p),'skus',
            (SELECT jsonb_agg(to_jsonb(s) ORDER BY s.id) FROM platform_sku_config s WHERE s.platform_product_id=p.id),
            'history',(SELECT jsonb_agg(to_jsonb(i) ORDER BY i.id) FROM publish_item i WHERE i.platform_product_id=p.id),
            'attempts',(SELECT jsonb_agg(to_jsonb(a) ORDER BY a.id) FROM publish_attempt a JOIN publish_item i ON a.item_id=i.id WHERE i.platform_product_id=p.id),
            'results',(SELECT jsonb_agg(to_jsonb(r) ORDER BY r.id) FROM publish_result r JOIN publish_attempt a ON a.id=r.attempt_id
                JOIN publish_item i ON a.item_id=i.id WHERE i.platform_product_id=p.id))::text FROM platform_product_config p WHERE p.id=?""",
            String::class.java, UUID.fromString(root(8)))
        assertTrue(before!!.contains("fixture-product-1"))
        assertEquals("PLATFORM_STILL_ON_SALE", call("POST", "/products/$id/archive", ArchiveInput(1), 409)["code"].asText())
        val archived = call("POST", "/products/$id/archive", ArchiveInput(1, true))
        assertEquals("archived", archived["product"]["state"].asText())
        assertEquals("on_sale", archived["platform_links"].single()["observed_state"].asText())
        val beforeJson = json.readTree(before)
        val currentRow = db.queryForObject("SELECT to_jsonb(p)::text FROM platform_product_config p WHERE p.id=?", String::class.java, UUID.fromString(root(8)))
        assertEquals(beforeJson["product"], json.readTree(currentRow))
        mapOf(
            "skus" to "SELECT to_jsonb(s)::text FROM platform_sku_config s WHERE platform_product_id=? ORDER BY id",
            "history" to "SELECT to_jsonb(i)::text FROM publish_item i WHERE platform_product_id=? ORDER BY id",
            "attempts" to "SELECT to_jsonb(a)::text FROM publish_attempt a JOIN publish_item i ON i.id=a.item_id WHERE i.platform_product_id=? ORDER BY a.id",
            "results" to "SELECT to_jsonb(r)::text FROM publish_result r JOIN publish_attempt a ON a.id=r.attempt_id JOIN publish_item i ON i.id=a.item_id WHERE i.platform_product_id=? ORDER BY r.id",
        ).forEach { (key, sql) ->
            assertEquals(beforeJson[key].toList(), db.queryForList(sql, String::class.java, UUID.fromString(root(8))).map(json::readTree))
        }
        val alreadyArchived = record("PlatformProductConfig", root(9))
        assertEquals("on_sale", call("GET", "/products/${alreadyArchived["product_id"].asText()}")["platform_links"].single()["observed_state"].asText())
        assertEquals(3, entities["PublishItem"].count { it["batch_id"].asText() == root(10) })
    }

    @Test
    fun `same merchant other store and other merchant cannot access or use foreign records`() {
        val product = create(ProductInput("仅第一门店", categoryId = id("00000000-0000-4000-8000-000000000006")))
        val productId = product["product"]["id"].asText()
        for (token in listOf(secondToken, otherToken)) {
            assertFalse(call("GET", "", token = token)["products"].any { it["id"].asText() == productId })
            call("GET", "/products/$productId", status = 404, token = token)
            call("PUT", "/products/$productId", ProductInput("跨界", expectedVersion = 1), 404, token)
            call("POST", "/products", ProductInput("跨界分类", categoryId = id("00000000-0000-4000-8000-000000000006")), 404, token)
        }
        call("GET", "", status = 401, token = null)
        call("GET", "", token = readerToken)
        call("POST", "/categories", CategoryInput("越权分类"), 403, readerToken)
        val nonLocal = request(HttpMethod.GET, "/api/v1/menu").header("Authorization", "Bearer $token").with {
            it.remoteAddr = "192.0.2.10"
            it
        }
        assertEquals(401, http.perform(nonLocal).andReturn().response.status)
    }

    @Test
    fun `deferred measured combo options and outcome scenarios stay identifiable in source fixtures`() {
        assertEquals((1..10).toList(), cases.map { it["id"].asInt() })
        val measured = entities["SaleRule"].first { it["product_id"].asText() == root(3) && it["kind"].asText() == "measured" }
        assertNotEquals(measured["source_price_id"].asText(), measured["id"].asText())
        assertTrue(measured["portion_quantity"].asText().toBigDecimal().signum() > 0)
        assertTrue(entities["Combo"].any { it["product_id"].asText() == root(4) })
        assertTrue(entities["ComboItem"].any { !it["replaces_item_id"].isNull })
        assertTrue(entities["OptionGroup"].filter { it["product_id"].asText() == root(5) }.any { it["required"].asBoolean() })
        assertEquals(setOf("succeeded", "failed", "pending_verification"),
            entities["PublishItem"].filter { it["batch_id"].asText() == root(10) }.map { it["status"].asText() }.toSet())
    }

    @Test
    fun `import uploads real files preserves order and retries only missing assets`() {
        val session = UUID.randomUUID()
        val files = (1..3).map(::photo)
        val manifest = ImportManifest(files.map { it.first })
        val pending = importCall("PUT", "/$session", manifest)
        assertEquals(manifest.pages.map { it.resourceId.toString() }, pending["pages"].map { it["resourceId"].asText() })
        val (meta, bytes) = files.first()
        val first = putPhoto(session, meta, bytes)
        assertTrue(first["uploaded"].asBoolean())
        assertEquals(first["assetId"], putPhoto(session, meta, bytes)["assetId"])
        putPhoto(session, files[1].first, files[1].second.copyOf(10), 422)
        val partial = importCall("GET", "/$session")
        assertEquals(listOf(true, false, false), partial["pages"].map { it["uploaded"].asBoolean() })
        // Retry after asking the server which assets already exist.
        files.drop(1).forEach { (metadata, body) -> putPhoto(session, metadata, body) }
        val finished = importCall("PUT", "/$session", manifest)
        assertEquals("UPLOADED", finished["status"].asText())
        assertEquals(3, finished["pages"].map { it["assetId"].asText() }.distinct().size)
        val response = http.perform(request(HttpMethod.GET, "/api/v1/imports/$session/pages/${meta.resourceId}/image")
            .header("Authorization", "Bearer $token")).andReturn().response
        assertArrayEquals(bytes, response.contentAsByteArray)
        assertEquals("image/png", response.contentType)
        val central = call("GET", "")["products"]
        assertFalse(central.any { it["id"].asText() == first["assetId"].asText() })
        importCall("PUT", "/$session", ImportManifest(files.reversed().map { it.first }), 409)
    }

    @Test
    fun `import authorizes merchant store and exact session and preserves uploaded bytes on cancel`() {
        val first = UUID.randomUUID()
        val later = UUID.randomUUID()
        val (meta, bytes) = photo(9)
        val (other, otherBytes) = photo(10)
        importCall("PUT", "/$first", ImportManifest(listOf(meta, other)))
        importCall("PUT", "/$later", ImportManifest(listOf(other)))
        val uploaded = putPhoto(first, meta, bytes)
        putPhoto(later, meta, bytes, 404)
        for (wrong in listOf(secondToken, otherToken)) {
            importCall("GET", "/$first", status = 404, bearer = wrong)
            importCall("GET", "/$first/pages/${meta.resourceId}/image", status = 404, bearer = wrong)
            putPhoto(first, meta, bytes, status = 404, bearer = wrong)
        }
        importCall("DELETE", "/$first", status = 204)
        assertEquals("CANCELED", importCall("GET", "/$first")["status"].asText())
        putPhoto(first, other, otherBytes, 409)
        importCall("GET", "/$first/pages/${meta.resourceId}/image", status = 404)
        val objectKey = db.queryForObject("SELECT object_key FROM source_asset WHERE id=?", String::class.java,
            UUID.fromString(uploaded["assetId"].asText()))
        assertArrayEquals(bytes, Files.readAllBytes(importRoot.resolve(objectKey!!)))
    }

    @Test
    fun `import rejects duplicate bytes and restores missing blob with original source asset identity`() {
        val session = UUID.randomUUID()
        val (meta, body) = photo(20)
        importCall("PUT", "/$session", ImportManifest(listOf(meta, meta.copy(resourceId = UUID.randomUUID()))), 400)
        importCall("PUT", "/$session", ImportManifest(listOf(meta)))
        putPhoto(session, meta.copy(sha256 = "0".repeat(64)), body, 409)
        val before = putPhoto(session, meta, body)
        val key = db.queryForObject("SELECT object_key FROM source_asset WHERE id=?", String::class.java,
            UUID.fromString(before["assetId"].asText()))
        Files.delete(importRoot.resolve(key!!))
        assertFalse(importCall("GET", "/$session")["pages"].single()["uploaded"].asBoolean())
        assertEquals(before["assetId"], putPhoto(session, meta, body)["assetId"])
    }

    @Test
    fun `new menu binds once across parallel first saves and retains both batches`() {
        val (session, work) = ownershipFixture(211, ImportIntent("NEW_MENU", menuName = "合成菜单待保存"))
        val task = work.task
        assertEquals(null, work.scope.menuId)
        assertTrue(recognitionCall("GET", "/$task/review")["categories"].isEmpty)
        val rows = (1..86).map { index ->
            val item = UUID.randomUUID()
            val edit = ReviewEdit("归属夹具菜品 $index", unit = "份", amount = if (index == 1) null else 1800L,
                draftOnly = index == 1)
            db.update("""
                INSERT INTO recognition_review_item
                    (id,merchant_id,store_id,task_id,page_id,source_regions,raw_name,normalized_name,sales_hint,reasons,state,edit)
                VALUES (?,?,?,?,?,'[]',?,?,'fixed','[]','confirmed',CAST(? AS jsonb))
            """.trimIndent(), item, merchant, store, task, work.page, edit.name, edit.name, json.writeValueAsString(edit))
            ReviewSelection(item, 1)
        }
        val oldMenuBefore = call("GET", "?menuId=$menu")["products"].map { it.uid("id") }
        val receiptPath = "/$task/save"
        val first = ReviewBatch(rows.take(21), menuName = "归属测试新菜单")
        recognitionCall("POST", receiptPath, first.copy(items = listOf(rows.first().copy(version = 2))), 409)
        assertTrue(recognitionCall("GET", "/$task")["task"]["target_menu_id"].isNull)
        assertFalse(menuDirectory().any { it["name"].asText() == first.menuName })
        recognitionCall("POST", receiptPath, first, 404, otherToken)
        recognitionCall("POST", receiptPath, first, 403, readerToken)

        val executor = java.util.concurrent.Executors.newFixedThreadPool(2)
        val results = try {
            val start = java.util.concurrent.CountDownLatch(1)
            val calls = List(2) { executor.submit<JsonNode> {
                start.await()
                recognitionCall("POST", receiptPath, first)
            } }
            start.countDown()
            calls.map { it.get(30, java.util.concurrent.TimeUnit.SECONDS) }
        } finally {
            executor.shutdownNow()
        }
        val initial = results.first()
        assertEquals(initial, results.last())
        val created = initial.uid("menuId")
        assertEquals(21, initial["productIds"].size())
        assertEquals(1, menuDirectory().count { it["name"].asText() == first.menuName })
        assertEquals(21, call("GET", "?menuId=$created")["products"].size())
        assertEquals(task, recognitionCall("GET", "/imports/$session")["task"].uid("id"))
        assertEquals(created, recognitionCall("GET", "/$task/review")["task"].uid("target_menu_id"))

        val next = recognitionCall("POST", receiptPath, ReviewBatch(rows.drop(21), menuName = "忽略后续批次名称"))
        assertEquals(created, next.uid("menuId"))
        assertEquals(65, next["productIds"].size())
        assertEquals(initial, recognitionCall("POST", receiptPath, first))
        val central = call("GET", "?menuId=$created")
        assertEquals(first.menuName, central["menu"]["name"].asText())
        assertEquals(86, central["products"].size())
        val missingId = initial["productIds"][0].asText()
        val missing = call("GET", "/products/$missingId?menuId=$created")
        assertTrue(missing["reference_prices"].single()["amount_minor"].isNull)
        assertEquals(oldMenuBefore, call("GET", "?menuId=$menu")["products"].map { it.uid("id") })
        assertEquals(86, recognitionCall("GET", "/$task/review")["items"].count { it["state"].asText() == "saved" })
        recognitionCall("GET", "/$task", status = 404, bearer = secondToken)
        call("GET", "?menuId=$created", status = 404, token = otherToken)
        val recent = recognitionCall("GET", "/tasks")["tasks"].first { it.uid("id") == task }
        assertEquals(session, recent.uid("client_session_id"))
        assertEquals(created, recent.uid("target_menu_id"))
    }

    @Test
    fun `recognition history keeps eight completed tasks per menu and protects shared image files`() {
        val destination = UUID.randomUUID()
        val separate = UUID.randomUUID()
        db.update("INSERT INTO master_menu(id,merchant_id,store_id,name) VALUES (?,?,?,'历史清理甲'),(?,?,?,'历史清理乙')",
            destination, merchant, store, separate, merchant, store)
        val completed = (181..190).mapIndexed { index, seed ->
            val (_, page) = ownershipFixture(seed, ImportIntent("APPEND", destination))
            db.update("UPDATE recognition_task SET status='succeeded',updated_at=now()-(? * interval '1 hour') WHERE id=?",
                12 - index, page.task)
            db.update("UPDATE recognition_review_item SET state='deleted',updated_at=now()-(? * interval '1 hour') WHERE task_id=?",
                12 - index, page.task)
            page
        }
        val otherTask = ownershipFixture(191, ImportIntent("APPEND", separate)).second
        db.update("UPDATE recognition_task SET status='succeeded' WHERE id=?", otherTask.task)
        val pending = ownershipFixture(192, ImportIntent("APPEND", destination)).second
        db.update("UPDATE recognition_task SET status='waiting_provider' WHERE id=?", pending.task)
        val expired = ownershipFixture(193, ImportIntent("APPEND", destination)).second
        db.update("UPDATE recognition_task SET status='failed',updated_at=now()-interval '31 days' WHERE id=?", expired.task)
        db.update("UPDATE recognition_review_item SET updated_at=now()-interval '31 days' WHERE task_id=?", expired.task)
        db.update("UPDATE recognition_page SET lease_until=NULL WHERE task_id=? AND status<>'processing'", expired.task)
        db.update("UPDATE recognition_page SET lease_until=now()-interval '1 hour' WHERE task_id=? AND status='processing'", expired.task)

        val shared = completed.first()
        val unshared = completed[1]
        val spare = call("POST", "/products?menuId=$destination", ProductInput("需保留的商品"), 201)["product"].uid("id")
        val asset = db.queryForObject("SELECT original_asset_id FROM recognition_page WHERE id=?", UUID::class.java, shared.page)
        db.update("UPDATE product SET image_asset_id=?,recognition_task_id=? WHERE id=?", asset, shared.task, spare)
        fun file(page: RecognitionPageWork): Path {
            val key = db.queryForObject("""
                SELECT a.object_key FROM recognition_page p JOIN source_asset a ON a.id=p.original_asset_id WHERE p.id=?
            """.trimIndent(), String::class.java, page.page)
            return importRoot.resolve(requireNotNull(key))
        }
        val sharedFile = file(shared)
        val unsharedFile = file(unshared)
        assertTrue(Files.isRegularFile(sharedFile) && Files.isRegularFile(unsharedFile))

        retention.sweep()
        retention.sweep()

        val historyIds = db.queryForList("SELECT id FROM recognition_task WHERE target_menu_id=?", UUID::class.java, destination).toSet()
        assertEquals(completed.drop(2).map { it.task }.toSet() + pending.task, historyIds)
        assertEquals(otherTask.task, recognitionCall("GET", "/${otherTask.task}")["task"].uid("id"))
        val product = call("GET", "/products/$spare?menuId=$destination")
        assertEquals(asset, product["product"].uid("image_asset_id"))
        assertTrue(product["product"]["recognition_task_id"].isNull)
        assertTrue(product["reference_prices"].single()["amount_minor"].isNull)
        assertTrue(Files.isRegularFile(sharedFile))
        assertFalse(Files.exists(unsharedFile))
    }

    @Test
    fun `deleted menu disappears and its recognition records are read only`() {
        val directory = "/api/v1/menus"
        val deleted = UUID.randomUUID()
        val fixtureName = "菜单删除合成样本"
        db.update("INSERT INTO master_menu(id,merchant_id,store_id,name) VALUES (?,?,?,?)", deleted, merchant, store, fixtureName)
        val (_, work) = ownershipFixture(224, ImportIntent("APPEND", menuId = deleted))
        val task = work.task
        assertTrue(menuDirectory().any { it.uid("id") == deleted })
        response(request(HttpMethod.DELETE, "$directory/$deleted"), 403, readerToken)
        response(request(HttpMethod.DELETE, "$directory/$deleted"), 404, otherToken)
        response(request(HttpMethod.DELETE, "$directory/$deleted"), 204, token)
        response(request(HttpMethod.DELETE, "$directory/$deleted"), 204, token)
        assertFalse(menuDirectory().any { it.uid("id") == deleted })
        assertTrue(menuDirectory().any { it.uid("id") == menu })
        call("GET", "?menuId=$deleted", status = 404)
        val history = recognitionCall("GET", "/tasks")["tasks"].first { it.uid("id") == task }
        assertTrue(history["menu_deleted"].asBoolean())
        assertEquals(fixtureName, history["menu_name"].asText())
        assertTrue(recognitionCall("GET", "/$task/review")["task"]["menu_deleted"].asBoolean())
        recognitionCall("POST", "/$task/cancel", status = 404)
        recognitionCall("POST", "/$task/retry", status = 404)
    }

    @Test
    fun `append uses the import target instead of the current menu and refuses rebinding`() {
        val target = UUID.randomUUID()
        db.update("INSERT INTO master_menu(id,merchant_id,store_id,name) VALUES (?,?,?,?)",
            target, merchant, store, "独立追加目标")
        val (session, work) = ownershipFixture(212, ImportIntent("APPEND", target))
        assertEquals(target, work.scope.menuId)
        assertEquals(menu, call("GET", "?menuId=$menu")["menu"].uid("id"))
        val (image, _) = photo(212)
        importCall("PUT", "/$session", ImportManifest(listOf(image), ImportIntent("APPEND", menu)), status = 409)
        val task = work.task
        val item = UUID.randomUUID()
        val review = recognitionCall("POST", "/$task/review/manual", ManualReviewDraft(item, 1))
        val added = review["items"].first { it.uid("id") == item }
        val decision = ReviewEdit("追加目标测试菜", unit = "份", amount = 1500)
        recognitionCall("PUT", "/$task/review/$item", ReviewAction(added["version"].asLong(), "confirm", decision))
        val batch = ReviewBatch(listOf(ReviewSelection(item, added["version"].asLong() + 1)))
        val receipt = recognitionCall("POST", "/$task/save", batch)
        assertEquals(target, receipt.uid("menuId"))
        assertTrue(call("GET", "?menuId=$target")["products"].any { it["name"].asText() == decision.name })
        assertFalse(call("GET", "?menuId=$menu")["products"].any { it["name"].asText() == decision.name })
    }

    private fun menuDirectory() = response(request(HttpMethod.GET, "/api/v1/menus"), 200, token)["menus"]

    private fun ownershipFixture(seed: Int, intent: ImportIntent): Pair<UUID, RecognitionPageWork> {
        val session = UUID.randomUUID()
        val (page, bytes) = photo(seed)
        importCall("PUT", "/$session", ImportManifest(listOf(page), intent))
        putPhoto(session, page, bytes)
        val task = recognitionCall("PUT", "/imports/$session")["task"].uid("id")
        val provider = OcrIdentity("ownership-$seed", "1", "fixture")
        db.update("UPDATE recognition_task SET status='queued',provider_name=?,engine_version=?,provider_kind=? WHERE id=?",
            provider.name, provider.version, provider.kind, task)
        val work = requireNotNull(recognition.claim(provider))
        recognition.complete(work, OcrReply(null, "{}", listOf(word("归属识别", .1, .2), word("18元", .5, .2))), null)
        return session to work
    }

    @Test
    fun `recognition waits when no approved provider and resumes page order with auditable review`() {
        val session = UUID.randomUUID()
        val fileA = photo(34)
        val fileB = photo(35)
        importCall("PUT", "/$session", ImportManifest(listOf(fileA.first, fileB.first)))
        putPhoto(session, fileA.first, fileA.second)
        recognitionCall("PUT", "/imports/$session", status = 409)
        putPhoto(session, fileB.first, fileB.second)
        val initial = recognitionCall("PUT", "/imports/$session")
        val task = initial["task"].uid("id")
        assertEquals("waiting_provider", initial["task"]["status"].asText())
        assertEquals(listOf(fileA.first.sha256, fileB.first.sha256), initial["pages"].map { it["original_sha256"].asText() })
        assertEquals(task, recognitionCall("PUT", "/imports/$session")["task"].uid("id"))
        assertEquals(task, recognitionCall("GET", "/imports/$session")["task"].uid("id"))
        assertEquals("waiting_provider", recognitionCall("POST", "/$task/retry")["task"]["status"].asText())
        recognitionCall("GET", "/$task/review", status = 404, bearer = otherToken)
        recognitionCall("GET", "/$task", status = 404, bearer = secondToken)
        assertEquals(emptyList<JsonNode>(), recognitionCall("GET", "/$task/review")["items"].toList())

        val provider = OcrIdentity("integration-coordinates", "1", "fixture")
        db.update("UPDATE recognition_task SET status='queued',provider_name=?,engine_version=?,provider_kind=? WHERE id=?",
            provider.name, provider.version, provider.kind, task)
        val first = requireNotNull(recognition.claim(provider))
        assertEquals(fileA.first.sha256, first.request.image.sha256)
        assertEquals(task, first.request.taskId)
        assertEquals(first.page, first.request.pageId)
        assertEquals(1, first.request.pageNumber)
        assertEquals(1, first.request.attemptNumber)
        val fixture = OcrReply("ordinary-fixture", """{"fixture":"ordinary"}""", listOf(
            word("热菜", .05,.08), word("标注牛肉", .05,.18), word("大份", .08,.23), word("35元/份", .58,.23),
            word("小份", .08,.28), word("24元/份", .58,.28), word("标注青菜", .05,.43),
        ))
        recognition.complete(first, fixture, null)
        val second = requireNotNull(recognition.claim(provider))
        assertEquals(fileB.first.sha256, second.request.image.sha256)
        recognition.complete(second, null, OcrFailure("FIXTURE_TIMEOUT", true))
        assertEquals("partial", recognitionCall("GET", "/$task")["task"]["status"].asText())
        // Requeue under the test identity. The real API cannot retry until an approved or explicitly configured provider is present.
        db.update("UPDATE recognition_task SET status='queued' WHERE id=?", task)
        db.update("UPDATE recognition_page SET status='queued' WHERE id=?", second.page)
        val retry = requireNotNull(recognition.claim(provider))
        assertEquals(second.page, retry.page)
        assertEquals(2, retry.request.attemptNumber)
        recognition.complete(retry, OcrReply("weighted-fixture", """{"fixture":"special"}""", listOf(
            word("麻辣烫", .05,.11), word("32元/斤", .52,.11), word("加料", .05,.21), word("3元", .60,.21),
        )), null)
        assertEquals("succeeded", recognitionCall("GET", "/$task")["task"]["status"].asText())
        assertEquals("""{"fixture":"ordinary"}""", db.queryForObject(
            "SELECT raw_payload FROM recognition_ocr_attempt WHERE id=?", String::class.java, first.claim))
        val rows = recognitionCall("GET", "/$task/review")["items"]
        val dish = rows.first { it["normalized_name"].asText() == "标注牛肉" }
        val missingPrice = rows.first { it["normalized_name"].asText() == "标注青菜" }
        val weighted = rows.first { it["sales_hint"].asText() == "measured" }
        assertEquals(2, dish["candidates"].size())
        assertEquals("斤", weighted["candidates"].single()["billing_unit"].asText())
        val selected = ReviewBatch(listOf(ReviewSelection(dish.uid("id"),1)))
        recognitionCall("POST", "/$task/save", selected, 400)
        val variants = dish["candidates"].map { c -> ReviewSku(
            c["suggested_spec"].asText(), "份", c["amount_minor"].asLong(), c.uid("id"), true) }
        val path = "/$task/review/${dish.uid("id")}"
        val draft = ReviewEdit("校对牛肉", mode = "variant", skus = variants)
        recognitionCall("PUT", path, ReviewAction(1,"save",draft))
        val same = recognitionCall("GET", "/$task/review")["items"].first { it.uid("id") == dish.uid("id") }
        assertEquals("校对牛肉", same["edit"]["name"].asText())
        recognitionCall("PUT", path, ReviewAction(1,"confirm",draft),409)
        recognitionCall("PUT", path, ReviewAction(2,"confirm",draft.copy(skus = variants.map { it.copy(confirmed = false) })),400)
        recognitionCall("PUT", path, ReviewAction(2,"confirm",draft))
        recognitionCall("PUT", "/$task/review/${missingPrice.uid("id")}", ReviewAction(1,"confirm",ReviewEdit("校对无价青菜",draftOnly = true)))
        recognitionCall("PUT", "/$task/review/${weighted.uid("id")}", ReviewAction(1,"confirm",
            ReviewEdit("校对麻辣烫", unit = "份", amount = 3200, candidateId = weighted["candidates"].single().uid("id"))),400)
        val batch = ReviewBatch(listOf(ReviewSelection(dish.uid("id"),3),ReviewSelection(missingPrice.uid("id"),2)))
        val receipt = recognitionCall("POST", "/$task/save", batch)
        assertEquals(receipt, recognitionCall("POST", "/$task/save", batch))
        val products = receipt["productIds"].map { call("GET", "/products/${it.asText()}") }
        assertEquals(2, products[0]["skus"].size())
        assertEquals(task.toString(), products[0]["product"]["recognition_task_id"].asText())
        assertEquals("draft", products[1]["product"]["state"].asText())
        assertTrue(products[1]["reference_prices"].single()["amount_minor"].isNull)
        assertTrue(products[1]["price_blockers"].any { it.asText() == "CONFIRMED_PRICE_REQUIRED" })
        assertEquals(3, db.queryForObject("SELECT count(*) FROM recognition_review_audit WHERE item_id=?", Int::class.java, dish.uid("id"))!!)
        val measured = ReviewEdit("校对麻辣烫", unit = "份", amount = 1780,
            portion = ReviewPortion("样例一份", "450".toBigDecimal(), "克"))
        recognitionCall("PUT", "/$task/review/${weighted.uid("id")}", ReviewAction(1,"confirm",measured))
        val weightResult = recognitionCall("POST", "/$task/save", ReviewBatch(listOf(ReviewSelection(weighted.uid("id"),2))))
        val weightProduct = call("GET", "/products/${weightResult["productIds"].single().asText()}")
        assertEquals(1780L, weightProduct["reference_prices"].single()["amount_minor"].asLong())
        assertEquals("克", weightProduct["sale_rules"].first { it["kind"].asText() == "measured" }["portion_unit"].asText())
        val offline = recognitionCall("GET", "/$task/review")["items"].first { it.uid("id") == weighted.uid("id") }
        assertEquals(3200L, offline["candidates"].single()["amount_minor"].asLong())
        assertEquals("斤", offline["candidates"].single()["billing_unit"].asText())

        val existing = call("POST", "/products", ProductInput("校对同名小料", billingUnit = "份", amountMinor = 200), 201)
        val addOn = rows.first { it["sales_hint"].asText() == "add_on" }
        recognitionCall("PUT", "/$task/review/${addOn.uid("id")}", ReviewAction(1, "confirm",
            ReviewEdit("校对同名小料", draftOnly = true)), 400)
        val manual = ManualReviewDraft(UUID.randomUUID(), addOn["page_no"].asInt())
        recognitionCall("POST", "/$task/review/manual", manual)
        recognitionCall("PUT", "/$task/review/${manual.id}", ReviewAction(1, "confirm", ReviewEdit("校对同名小料", draftOnly = true)))
        val duplicate = ReviewBatch(listOf(ReviewSelection(manual.id, 2)))
        assertEquals("RECOGNITION_DUPLICATE", recognitionCall("POST", "/$task/save", duplicate, 409)["code"].asText())
        val newItem = recognitionCall("POST", "/$task/save", duplicate.copy(keepDuplicates = true))["productIds"].single()
        assertNotEquals(existing["product"]["id"], newItem)
        assertEquals("active", call("GET", "/products/${existing["product"]["id"].asText()}")["product"]["state"].asText())
    }

    @Test
    fun `flyway V8 relationship metadata matches existing entity definitions`() {
        val versions = db.queryForList("SELECT version FROM flyway_schema_history WHERE success ORDER BY installed_rank",
            String::class.java)
        assertEquals((1..16).map(Int::toString), versions)
        fun metadata(table: String) = db.queryForList("""
            SELECT column_name,data_type,is_nullable,column_default
            FROM information_schema.columns
            WHERE table_schema='public' AND table_name=?
              AND column_name IN ('created_at','updated_at','version')
            ORDER BY column_name
        """.trimIndent(), table)

        val expected = metadata("product")
        assertEquals(listOf("created_at", "updated_at", "version"), expected.map { it["column_name"] })
        listOf("combo", "combo_item", "option_group", "option_item").forEach { table ->
            assertEquals(expected, metadata(table), table)
        }
    }

    @Test
    fun `expired page lease is reclaimed and stale results cannot duplicate OCR evidence or confirmed products`() {
        val session = UUID.randomUUID()
        val (image, bytes) = photo(80)
        importCall("PUT", "/$session", ImportManifest(listOf(image)))
        putPhoto(session, image, bytes)
        val task = recognitionCall("PUT", "/imports/$session")["task"].uid("id")
        val provider = OcrIdentity("closure-fixture", "1", "fixture")
        db.update("UPDATE recognition_task SET status='queued',provider_name=?,engine_version=?,provider_kind=? WHERE id=?",
            provider.name, provider.version, provider.kind, task)
        val abandoned = requireNotNull(recognition.claim(provider))
        db.update("UPDATE recognition_page SET lease_until=now()-interval '1 second' WHERE id=?", abandoned.page)
        val resumed = requireNotNull(recognition.claim(provider))
        assertEquals(abandoned.page, resumed.page)
        assertEquals(2, resumed.request.attemptNumber)
        val reply = OcrReply("resumed", """{"fixture":"closure"}""", listOf(
            word("家常测试套餐", .05,.14), word("58元/份", .62,.14),
            word("包含：测试米饭", .06,.18), word("加料：煎蛋加2元", .06,.22),
        ))
        recognition.complete(abandoned, reply, null)
        recognition.complete(resumed, reply, null)
        recognition.complete(resumed, reply, null)
        assertEquals("PROCESS_INTERRUPTED", db.queryForObject("SELECT error_code FROM recognition_ocr_attempt WHERE id=?",
            String::class.java, abandoned.claim))
        assertEquals(4, db.queryForObject("SELECT count(*) FROM recognition_region WHERE page_id=?", Int::class.java, resumed.page)!!)
        val detected = recognitionCall("GET", "/$task/review")["items"].single()
        assertEquals(setOf("combo_component","option"), detected["relation_hints"].map { it["kind"].asText() }.toSet())
        assertEquals(detected["source_spans"].map { it["id"].asText() }.toSet(),
            detected["relation_hints"].map { it["regionId"].asText() }.toSet() + detected["source_region_id"].asText())
        val detectedId = detected.uid("id")
        val component = create(ProductInput("测试米饭", billingUnit = "碗", amountMinor = 200))["product"].uid("id")
        val relationEdit = ReviewEdit("家常测试套餐", unit = "份", amount = 5800, salesUnit = "套",
            combo = listOf(ReviewComboItem(component, "2".toBigDecimal(), extraMinor = 0)),
            optionGroups = listOf(ReviewOptionGroup("配菜", options = listOf(ReviewOption("煎蛋", 200), ReviewOption("不加", 0)))))
        recognitionCall("PUT", "/$task/review/$detectedId", ReviewAction(1,"confirm",
            relationEdit.copy(combo = emptyList())), 400)
        recognitionCall("PUT", "/$task/review/$detectedId", ReviewAction(1,"confirm",
            relationEdit.copy(optionGroups = listOf(ReviewOptionGroup("配菜", options = listOf(ReviewOption("煎蛋", null)))))), 400)
        recognitionCall("PUT", "/$task/review/$detectedId", ReviewAction(1,"confirm",relationEdit))
        val selections = ReviewBatch(listOf(ReviewSelection(detectedId,2)))
        val receipt = recognitionCall("POST", "/$task/save", selections)
        val product = receipt["productIds"].single().asText()
        val central = call("GET", "/products/$product")
        val combo = central["combo"]
        val part = combo["items"].single()
        val group = central["option_groups"].single()
        val options = group["items"].toList()
        assertEquals(component.toString(), part["component_product_id"].asText())
        assertEquals("2", part["quantity"].asText())
        assertEquals(0L, part["extra_minor"].asLong())
        assertFalse(group["required"].asBoolean())
        assertEquals(0, group["min_select"].asInt())
        assertEquals(1, group["max_select"].asInt())
        assertEquals(mapOf("煎蛋" to 200L, "不加" to 0L),
            options.associate { it["name"].asText() to it["extra_minor"].asLong() })
        assertEquals(setOf("fixed","combo","options"), central["sale_rules"].map { it["kind"].asText() }.toSet())
        (listOf(combo, part, group) + options).forEach { row ->
            assertEquals(1L, row["version"].longValue())
            val created = OffsetDateTime.parse(row["created_at"].asText())
            assertEquals(created, OffsetDateTime.parse(row["updated_at"].asText()))
        }
        fun savedRevision() = repo.rows("""
            SELECT to_jsonb(r) FROM menu_revision r
            WHERE r.id=(SELECT saved_revision_id FROM master_menu WHERE id=:id)
        """.trimIndent(), mapOf("id" to menu)).single()
        val revision = savedRevision()
        val snapshot = revision["snapshot"]
        assertEquals(central["product"], snapshot["products"].single { it["id"].asText() == product })
        assertEquals(combo.deepCopy<ObjectNode>().apply { remove(listOf("items", "groups")) },
            snapshot["combos"].single { it["product_id"].asText() == product })
        val persistedPart = snapshot["combo_items"].single { it["combo_id"] == combo["id"] }
        assertEquals(0, persistedPart["quantity"].decimalValue().compareTo(part["quantity"].asText().toBigDecimal()))
        val detailPart = part.deepCopy<ObjectNode>().apply {
            remove(listOf("component_name", "component_sku_name", "available", "quantity"))
        }
        assertEquals(detailPart, persistedPart.deepCopy<ObjectNode>().apply { remove("quantity") })
        assertEquals(group.deepCopy<ObjectNode>().apply { remove("items") },
            snapshot["option_groups"].single { it["product_id"].asText() == product })
        assertEquals(options.map { it.deepCopy<ObjectNode>().apply { remove("used_in_saved_revision") } }.toSet(),
            snapshot["option_items"].filter { it["group_id"] == group["id"] }.toSet())
        assertEquals(receipt, recognitionCall("POST", "/$task/save", selections))
        assertEquals(central, call("GET", "/products/$product"))
        assertEquals(revision, savedRevision())

        val manual = ManualReviewDraft(UUID.randomUUID(), 1)
        fun added() = recognitionCall("POST", "/$task/review/manual", manual)["items"].filter { it.uid("id") == manual.id }.single()
        assertEquals(added(), added())
        assertTrue(added()["source_region_id"].isNull)
        val manualInput = ReviewEdit("补录未定价", draftOnly = true, salesUnit = "碗")
        recognitionCall("PUT", "/$task/review/${manual.id}", ReviewAction(1,"confirm",manualInput))
        val manualReceipt = recognitionCall("POST", "/$task/save", ReviewBatch(listOf(ReviewSelection(manual.id,2))))
        val manualResult = call("GET", "/products/${manualReceipt["productIds"].single().asText()}")
        assertEquals("draft", manualResult["product"]["state"].asText())
        assertTrue(manualResult["product"]["source_region_id"].isNull)
        assertTrue(manualResult["reference_prices"].single()["amount_minor"].isNull)
        assertEquals("碗", added()["edit"]["salesUnit"].asText())
    }

    @Test
    fun `canceling the recognition task keeps its exact imported original`() {
        val session = UUID.randomUUID()
        val (meta, body) = photo(55)
        importCall("PUT", "/$session", ImportManifest(listOf(meta)))
        putPhoto(session, meta, body)
        val task = recognitionCall("PUT", "/imports/$session")["task"].uid("id")
        assertEquals("canceled", recognitionCall("POST", "/$task/cancel")["task"]["status"].asText())
        assertEquals("canceled", recognitionCall("PUT", "/imports/$session")["task"]["status"].asText())
        val original = http.perform(request(HttpMethod.GET, "/api/v1/imports/$session/pages/${meta.resourceId}/image")
            .header("Authorization", "Bearer $token")).andReturn().response
        assertArrayEquals(body, original.contentAsByteArray)
    }

    private fun word(text: String, x: Double, y: Double) = OcrRegion(text, listOf(OcrPoint(x,y),OcrPoint(x+.10,y),
        OcrPoint(x+.10,y+.026),OcrPoint(x,y+.026)))

    private fun recognitionCall(verb: String, path: String, body: Any? = null, status: Int = 200, bearer: String = token): JsonNode {
        val req = request(HttpMethod.valueOf(verb), "/api/v1/recognition$path")
        if (body != null) req.contentType("application/json").content(json.writeValueAsString(body))
        return response(req, status, bearer)
    }

    private fun photo(offset: Int): Pair<ImportPageInput, ByteArray> {
        val image = BufferedImage(640, 480, BufferedImage.TYPE_INT_RGB)
        image.setRGB(7, 20, offset)
        val bytes = ByteArrayOutputStream().also { ImageIO.write(image, "png", it) }.toByteArray()
        val hash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes))
        return ImportPageInput(UUID.randomUUID(), "gallery", "image/png", bytes.size.toLong(), 640, 480, 1, hash,
            Instant.now()) to bytes
    }

    private fun importCall(verb: String, path: String, body: Any? = null, status: Int = 200, bearer: String = token): JsonNode {
        val req = request(HttpMethod.valueOf(verb), "/api/v1/imports$path")
        if (body != null) req.contentType("application/json").content(json.writeValueAsString(body))
        return response(req, status, bearer)
    }

    private fun putPhoto(session: UUID, meta: ImportPageInput, body: ByteArray, status: Int = 200, bearer: String = token) =
        response(request(HttpMethod.PUT, "/api/v1/imports/$session/pages/${meta.resourceId}")
            .header("X-Content-SHA256", meta.sha256).contentType("application/octet-stream").content(body), status, bearer)


    @Test
    fun measuredRulesRequireSeparateExplicitConfirmation() {
        val measurement = MeasuredInput(BigDecimal("150.125"), "克", "盒", 1290)
        val input = ProductInput("称重规则测试", mode = "measured", billingUnit = "斤", amountMinor = 3200, measured = measurement)
        val pending = create(input)
        val id = pending["product"]["id"].asText()
        assertEquals("measured", pending["mode"].asText())
        assertEquals("incomplete", pending["product"]["state"].asText())
        assertTrue(pending["price_blockers"].any { it.asText() == "CONFIRMED_PRICE_REQUIRED" })
        val result = call("PUT", "/products/$id", input.copy(expectedVersion = pending["product"]["version"].asLong(),
            measured = measurement.copy(confirmed = true)))
        val rule = result["sale_rules"].single()
        val price = result["reference_prices"].single()
        assertEquals("150.125", rule["portion_quantity"].asText())
        assertEquals("克", rule["portion_unit"].asText())
        assertEquals("盒", rule["portion_sales_unit"].asText())
        assertEquals(1290L, rule["portion_price_minor"].asLong())
        assertEquals(3200L, price["amount_minor"].asLong())
        assertEquals("斤", price["billing_unit"].asText())
        assertEquals(price["id"], rule["source_price_id"])
        assertFalse(rule["confirmed_at"].isNull)
        assertEquals("active", result["product"]["state"].asText())
        assertTrue(result["price_blockers"].isEmpty)
        assertEquals(result, call("GET", "/products/$id"))
        call("PUT", "/products/$id", input.copy(expectedVersion = result["product"]["version"].asLong(),
            amountMinor = null, measured = measurement.copy(confirmed = true)), 400)
        assertEquals(result, call("GET", "/products/$id"))
        val draft = create(ProductInput("称重缺价草稿测试", mode = "measured", billingUnit = "两", saveAsDraft = true))
        assertTrue(draft["reference_prices"].single()["amount_minor"].isNull)
        assertTrue(draft["sale_rules"].single()["portion_price_minor"].isNull)
    }

    @Test
    fun combinedVariantsComboOptionsKeepRelationsAndSnapshots() {
        val ingredient = create(ProductInput("基础组成测试", billingUnit = "份", amountMinor = 1000))
        val alternate = create(ProductInput("替换菜品测试", mode = "variant",
            skus = listOf(SkuInput(name = "常规", billingUnit = "份", amountMinor = 1600))))
        val ingredientId = UUID.fromString(ingredient["product"]["id"].asText())
        val alternateId = UUID.fromString(alternate["product"]["id"].asText())
        val skuId = UUID.fromString(alternate["skus"].single()["id"].asText())
        val groups = listOf(
            OptionGroupInput(name = "锅底", required = true, minSelect = 1, maxSelect = 1, items = listOf(
                OptionInput(name = "清汤", extraMinor = 0), OptionInput(name = "番茄", extraMinor = 800))),
            OptionGroupInput(name = "加料", minSelect = 0, maxSelect = 1, items = listOf(OptionInput(name = "虾滑", extraMinor = 1800))),
        )
        val combo = ComboInput("家庭餐", listOf(
            ComboItemInput(key = "base", productId = ingredientId, quantity = BigDecimal("1.500"), extraMinor = 0),
            ComboItemInput(key = "alternative", productId = alternateId, skuId = skuId, quantity = BigDecimal.ONE,
                extraMinor = 600, replacesKey = "base"),
        ))
        val input = ProductInput("组合套餐测试", mode = "variant", skus = listOf(
            SkuInput(name = "双人份", billingUnit = "套", amountMinor = 8800),
            SkuInput(name = "三人份", billingUnit = "套", amountMinor = 11800),
        ), structure = SalesStructureInput(combo, groups))
        val result = create(input)
        val id = result["product"]["id"].asText()
        assertEquals(result, call("GET", "/products/$id"))
        assertEquals(setOf("variant", "combo", "options"), result["sale_rules"].map { it["kind"].asText() }.toSet())
        val base = result["combo"]["items"][0]
        val replacement = result["combo"]["items"][1]
        assertEquals(base["id"], replacement["replaces_item_id"])
        assertEquals("1.5", base["quantity"].asText())
        assertEquals(skuId.toString(), replacement["component_sku_id"].asText())
        val choices = call("GET", "/products/components")["products"]
        assertTrue(choices.any { it["id"].asText() == alternateId.toString() })
        assertFalse(choices.any { it["id"].asText() == id })
        val editedGroups = groups.map { group ->
            val stored = result["option_groups"].first { it["name"].asText() == group.name }
            group.copy(id = UUID.fromString(stored["id"].asText()), items = group.items.map { option ->
                option.copy(id = UUID.fromString(stored["items"].first { it["name"].asText() == option.name }["id"].asText()),
                    active = option.name != "番茄")
            })
        }
        val newCombo = combo.copy(name = "调整后家庭餐", items = listOf(
            combo.items[0].copy(id = UUID.fromString(base["id"].asText()), quantity = BigDecimal("2")),
            combo.items[1].copy(id = UUID.fromString(replacement["id"].asText()), extraMinor = 650),
        ))
        val edit = input.copy(expectedVersion = result["product"]["version"].asLong(),
            skus = input.skus.map { sku ->
                sku.copy(id = UUID.fromString(result["skus"].first { it["name"].asText() == sku.name }["id"].asText()))
            }, structure = SalesStructureInput(newCombo, editedGroups))
        val revised = call("PUT", "/products/$id", edit)
        assertEquals("调整后家庭餐", revised["combo"]["name"].asText())
        assertEquals(base["id"], revised["combo"]["items"][0]["id"])
        assertEquals("2", revised["combo"]["items"][0]["quantity"].asText())
        assertEquals(650L, revised["combo"]["items"][1]["extra_minor"].asLong())
        assertTrue(revised["option_groups"].flatMap { it["items"].toList() }.any { it["name"].asText() == "番茄" &&
            !it["active"].asBoolean() && it["used_in_saved_revision"].asBoolean() })
        call("PUT", "/products/$id", edit, 409)
        val latest = edit.copy(expectedVersion = revised["product"]["version"].asLong())
        call("PUT", "/products/$id", latest.copy(structure = SalesStructureInput(newCombo,
            editedGroups.map { it.copy(items = it.items.filterNot { option -> option.name == "番茄" }) })), 400)
        val wrongSku = newCombo.copy(items = newCombo.items.map { it.copy(skuId = skuId, productId = ingredientId) })
        call("PUT", "/products/$id", latest.copy(structure = SalesStructureInput(wrongSku, editedGroups)), 400)
        val nested = combo.copy(items = listOf(combo.items[0].copy(productId = UUID.fromString(id))))
        call("POST", "/products", input.copy(name = "套餐嵌套校验", structure = SalesStructureInput(nested)), 400)
        val other = call("POST", "/products", ProductInput("门店隔离测试", billingUnit="份", amountMinor=100), 201, secondToken)
        val foreign = combo.copy(items = listOf(combo.items[0].copy(productId = UUID.fromString(other["product"]["id"].asText()))))
        call("POST", "/products", input.copy(name = "门店串用校验", structure = SalesStructureInput(foreign)), 404)
        assertEquals(revised, call("GET", "/products/$id"))
        val originalPart = json.writeValueAsString(listOf(mapOf("id" to base["id"].asText(), "quantity" to BigDecimal("1.5"))))
        assertEquals(true, db.queryForObject("""SELECT EXISTS (SELECT 1 FROM menu_revision r
            WHERE r.menu_id=? AND r.snapshot->'combo_items' @> CAST(? AS jsonb))""", Boolean::class.java, menu, originalPart))
    }

    @Test
    fun relationDraftsReopenAndUnusedOptionsCanBeDeleted() {
        val unfilled = SalesStructureInput(ComboInput("待补充套餐", listOf(ComboItemInput(key = "draft-part"))),
            listOf(OptionGroupInput(name = "待补充组", required = true, minSelect = 1, maxSelect = 2,
                items = listOf(OptionInput(name = "未知加价")))))
        val draft = create(ProductInput("不完整组合草稿测试", saveAsDraft = true, structure = unfilled))
        val id = draft["product"]["id"].asText()
        assertEquals("draft", draft["product"]["state"].asText())
        assertTrue(draft["combo"].isNull)
        assertTrue(draft["sales_draft"]["optionGroups"][0]["items"][0]["extraMinor"].isNull)
        assertEquals(draft, call("GET", "/products/$id"))
        call("PUT", "/products/$id", ProductInput("不完整组合草稿测试", billingUnit = "份", amountMinor = 100,
            expectedVersion = draft["product"]["version"].asLong(), structure = unfilled), 400)
        val unused = SalesStructureInput(optionGroups = listOf(OptionGroupInput(name = "临时加料", minSelect = 0, maxSelect = 1,
            items = listOf(OptionInput(name = "待删加料", extraMinor = 0)))))
        val saved = call("PUT", "/products/$id", ProductInput("不完整组合草稿测试", saveAsDraft = true,
            expectedVersion = draft["product"]["version"].asLong(), structure = unused))
        assertFalse(saved["option_groups"].single()["items"].single()["used_in_saved_revision"].asBoolean())
        val deleted = call("PUT", "/products/$id", ProductInput("不完整组合草稿测试", saveAsDraft = true,
            expectedVersion = saved["product"]["version"].asLong(), structure = SalesStructureInput()))
        assertTrue(deleted["option_groups"].isEmpty)
        assertTrue(deleted["sales_draft"].isNull)
    }


    @Test
    fun semanticEvidencePrecedesPairingAndRecordsUsageWithoutWritingProducts() {
        val (work, _) = semanticPageWork(160)
        val reply = OcrReply("semantic-ocr", """{"fixture":"semantic"}""", listOf(
            word("语义测试排骨", .04,.14), word("38元/份", .65,.14),
            word("未定价语义菜", .04,.32), word("酸菜鱼", .04,.55), word("32元/斤", .65,.55),
            word("未归属标题", .04,.70),
        ))
        val page = requireNotNull(recognition.prepareSemantic(work, reply, SemanticRoute("fixture", QWEN_MENU_MODEL)))
        val regionIds = page.regions.map { it.id.toString() }
        assertEquals(6, db.queryForObject("SELECT count(*) FROM recognition_region WHERE page_id=?", Int::class.java, work.page))
        assertEquals("""{"fixture":"semantic"}""", db.queryForObject(
            "SELECT raw_payload FROM recognition_ocr_attempt WHERE id=?", String::class.java, work.claim))
        assertEquals(0, recognitionCall("GET", "/${work.task}/review")["items"].size())
        fun item(n: Int, hint: String, p: Int? = null) = mapOf(
            "name_region_ids" to listOf(regionIds[n]), "category_region_id" to null,
            "sales_hint" to hint, "price_candidates" to listOfNotNull(p?.let {
                mapOf("region_id" to regionIds[it], "role" to if (hint == "measured") "weight" else "sale",
                    "spec_region_ids" to emptyList<String>())
            }), "combo_components" to emptyList<String>(), "option_groups" to emptyList<String>(),
            "uncertainties" to emptyList<String>(),
        )
        val wire = json.writeValueAsString(mapOf("contract_version" to SEMANTIC_CONTRACT,
            "items" to listOf(item(0,"fixed",1),item(2,"fixed"),item(3,"measured",4)),
            "unassigned_region_ids" to listOf(regionIds[5])))
        val validated = SemanticContract(json).validate(wire, page, page.regions.map { it.id }.toSet())
        val result = SemanticResult("succeeded", SemanticCall(wire, "synthetic-request", 320, 160), 23, validated)
        recognition.finishSemantic(work, page, result)
        recognition.finishSemantic(work, page, result)
        val review = recognitionCall("GET", "/${work.task}/review")
        assertEquals("fixture", review["pages"].single()["semantic_provider"].asText())
        assertEquals("succeeded", review["pages"].single()["semantic_status"].asText())
        val items = review["items"].toList()
        assertEquals(3, items.size)
        val unmatched = review["unassigned_spans"].single()
        assertEquals(regionIds[5], unmatched["id"].asText())
        assertEquals("未归属标题", unmatched["raw_text"].asText())
        assertEquals(3800L, items[0]["candidates"].single()["amount_minor"].asLong())
        assertTrue(items[1]["candidates"].isEmpty)
        assertTrue(items[1]["edit"]["amount"].isNull)
        assertEquals("weight", items[2]["candidates"].single()["price_role"].asText())
        assertTrue(items[2]["edit"]["amount"].isNull)
        val audit = db.queryForMap("SELECT * FROM recognition_semantic_attempt WHERE page_id=?", work.page)
        assertEquals(320, audit["input_tokens"])
        assertEquals(160, audit["output_tokens"])
        assertEquals("synthetic-request", audit["request_id"])
        assertTrue(audit["summary"].toString().contains(regionIds[5]))
        assertEquals(0, db.queryForObject("SELECT count(*) FROM product WHERE recognition_task_id=?", Int::class.java, work.task))
        recognitionCall("GET", "/${work.task}/review", status = 404, bearer = otherToken)
        recognitionCall("GET", "/${work.task}/review", status = 404, bearer = secondToken)
        val first = items[0]
        val change = ReviewEdit("人工修改的语义测试排骨", mode = "fixed", unit = "份", amount = 3900)
        recognitionCall("PUT", "/${work.task}/review/${first.uid("id")}", ReviewAction(1,"save",change))
        recognitionCall("PUT", "/${work.task}/review/${first.uid("id")}", ReviewAction(2,"confirm",change))
        val saved = recognitionCall("POST", "/${work.task}/save", ReviewBatch(listOf(ReviewSelection(first.uid("id"),3))))
        val central = call("GET", "/products/${saved["productIds"].single().asText()}")
        assertEquals(3900L, central["reference_prices"].single()["amount_minor"].asLong())
        assertEquals("人工修改的语义测试排骨", central["product"]["name"].asText())
    }

    @Test
    fun semanticFallbackStoresSafeDiagnosticAndSkipsMenuTitle() {
        val (work, provider) = semanticPageWork(170)
        val reply = OcrReply(null, "{}", listOf(
            word("演示菜单·合成场景", .04,.02), word("热菜", .04,.15), word("红烧排骨", .04,.30),
            word("38元/份", .65,.30), word("清炒时蔬", .04,.48),
        ))
        val route = SemanticRoute("fixture", QWEN_MENU_MODEL)
        val page = requireNotNull(recognition.prepareSemantic(work, reply, route))
        val wire = mapOf("contract_version" to SEMANTIC_CONTRACT, "unassigned_region_ids" to listOf("@1"),
            "items" to listOf(mapOf("name_region_ids" to listOf("@3"), "category_region_id" to "@2", "sales_hint" to "fixed",
                "price_candidates" to emptyList<String>(), "option_groups" to emptyList<String>(), "uncertainties" to emptyList<String>(),
                "untrusted_secret_like_key" to "untrusted_model_payload")))
        val file = Files.createTempFile(importRoot, "semantic-diagnostic-", ".json")
        Files.writeString(file, json.writeValueAsString(mapOf(work.request.image.sha256 to wire)))
        val environment = MockEnvironment().withProperty("MENU_SEMANTIC_ENABLED", "true")
            .withProperty("MENU_SEMANTIC_FIXTURE_FILE", file.toString())
        environment.setActiveProfiles("ocr-semantic-fixtures")
        val semantic = RecognitionSemantic(json, environment)
        assertEquals(route, semantic.route(work, provider))
        val result = semantic.run(work, page, route) { recognition.canSendSemantic(work) }
        assertNull(result.call.content)
        recognition.finishSemantic(work, page, result)

        val audit = db.queryForMap("SELECT provider, status, error_code, summary FROM recognition_semantic_attempt WHERE page_id=?", work.page)
        assertEquals("fixture", audit["provider"])
        assertEquals("fallback", audit["status"])
        assertEquals("SEMANTIC_CONTRACT_INVALID", audit["error_code"])
        val summary = json.readTree(audit["summary"].toString())
        assertEquals("rules", summary["candidate_source"].asText())
        assertEquals(json.readTree("""{"code":"FIELD_MISSING","field_path":"items[0].combo_components"}"""), summary["diagnostic"])
        assertFalse(summary.toString().contains("untrusted_"))
        val review = recognitionCall("GET", "/${work.task}/review")["items"].associateBy { it["normalized_name"].asText() }
        assertEquals(setOf("红烧排骨", "清炒时蔬"), review.keys)
        assertEquals(3800L, review.getValue("红烧排骨")["candidates"].single()["amount_minor"].asLong())
        assertTrue(review.getValue("清炒时蔬")["candidates"].isEmpty)
        val products = db.queryForObject("SELECT count(*) FROM product WHERE recognition_task_id=?", Int::class.java, work.task)
        assertEquals(0, requireNotNull(products))
    }

    @Test
    fun `review saves selected SKU and add on associations without standalone products`() {
        val variant = create(ProductInput("复核组成多规格", mode = "variant", skus = listOf(
            SkuInput(name = "小份", billingUnit = "份", amountMinor = 900),
            SkuInput(name = "大份", billingUnit = "份", amountMinor = 1500),
            SkuInput(name = "停用档", billingUnit = "份", amountMinor = 1600, active = false),
        )))
        val fixed = create(ProductInput("复核组成无规格", billingUnit = "份", amountMinor = 600))
        val variantId = variant["product"].uid("id")
        val fixedId = fixed["product"].uid("id")
        val largeSku = variant["skus"].first { it["name"].asText() == "大份" }.uid("id")
        val (work, _) = semanticPageWork(164)
        val reply = OcrReply(null, "{}", listOf(
            word("复核家庭套餐", .04,.15), word("复核独立加料", .04,.30), word("复核另一加料", .04,.45),
        ))
        val page = requireNotNull(recognition.prepareSemantic(work, reply, SemanticRoute("fixture", QWEN_MENU_MODEL)))
        val source = page.regions.map { it.id.toString() }
        val wire = json.writeValueAsString(mapOf("contract_version" to SEMANTIC_CONTRACT, "unassigned_region_ids" to emptyList<String>(),
            "items" to listOf("combo", "add_on", "add_on").mapIndexed { i, hint -> mapOf(
                "name_region_ids" to listOf(source[i]), "sales_hint" to hint, "category_region_id" to null,
                "price_candidates" to emptyList<String>(), "combo_components" to emptyList<String>(),
                "option_groups" to emptyList<String>(), "uncertainties" to emptyList<String>(),
            ) }))
        recognition.finishSemantic(work, page, SemanticResult("succeeded", output =
            SemanticContract(json).validate(wire, page, page.regions.map { it.id }.toSet())))
        val path = "/${work.task}/review"
        val review = recognitionCall("GET", path)
        val combo = review["items"][0].uid("id")
        val addOn = review["items"][1].uid("id")
        val another = review["items"][2].uid("id")
        val components = review["component_products"]
        assertEquals(2, components.first { it.uid("id") == variantId }["skus"].size())
        assertTrue(components.first { it.uid("id") == fixedId }["skus"].isEmpty)
        recognitionCall("PUT", "$path/$addOn", ReviewAction(1, "confirm", ReviewEdit("独立加料", draftOnly = true)), 400)
        val attach = ReviewAddOn(1, combo, "review", "人工核对加料", null)
        recognitionCall("POST", "$path/$addOn/add-on", attach, 404, otherToken)
        val attached = recognitionCall("POST", "$path/$addOn/add-on", attach)
        val host = attached["items"].first { it.uid("id") == combo }
        val group = host["edit"]["optionGroups"].single()
        assertTrue(group["options"].single()["extraMinor"].isNull)
        assertEquals(source[1], host["relation_hints"].single()["evidenceIds"].single().asText())
        recognitionCall("POST", "$path/$addOn/add-on", attach, 409)
        val pending = ReviewAddOn(1, fixedId, "central", "核对中央加料", null)
        val withPending = recognitionCall("POST", "$path/$another/add-on", pending)
        val pendingHint = withPending["items"].first { it.uid("id") == another }["relation_hints"].last()["details"]
        assertTrue(pendingHint["pending"].asBoolean())
        assertTrue(pendingHint["extraMinor"].isNull)
        assertTrue(call("GET", "/products/$fixedId")["option_groups"].isEmpty)
        recognitionCall("POST", "$path/$another/add-on", pending.copy(version = 2, extraMinor = 250))
        recognitionCall("POST", "$path/$another/add-on", pending.copy(version = 2, extraMinor = 250), 409)
        val fixedGroup = call("GET", "/products/$fixedId")["option_groups"].single()
        assertEquals(250, fixedGroup["items"].single()["extra_minor"].asInt())
        val parts = listOf(ReviewComboItem(variantId, BigDecimal("2"), largeSku, 350),
            ReviewComboItem(fixedId, BigDecimal.ONE, extraMinor = 0))
        val edit = ReviewEdit("复核家庭套餐", unit = "套", amount = 5900, combo = parts,
            optionGroups = listOf(ReviewOptionGroup("加料", options = listOf(ReviewOption("人工核对加料", 150, addOn)), generatedForAddOns = true)))
        val version = host["version"].asLong()
        recognitionCall("PUT", "$path/$combo", ReviewAction(version, "confirm", edit.copy(combo =
            listOf(parts[0], parts[1].copy(skuId = largeSku)))), 400)
        recognitionCall("PUT", "$path/$combo", ReviewAction(version, "confirm", edit.copy(combo =
            listOf(parts[0].copy(skuId = null), parts[1]))), 400)
        recognitionCall("PUT", "$path/$combo", ReviewAction(version, "confirm", edit.copy(optionGroups =
            listOf(ReviewOptionGroup("加料", options = listOf(ReviewOption("人工核对加料", null, addOn)), generatedForAddOns = true)))), 400)
        recognitionCall("PUT", "$path/$combo", ReviewAction(version, "confirm", edit))
        val receipt = ReviewBatch(listOf(ReviewSelection(combo, version + 1)))
        val saved = recognitionCall("POST", "/${work.task}/save", receipt)
        assertEquals(saved, recognitionCall("POST", "/${work.task}/save", receipt))
        val central = call("GET", "/products/${saved["productIds"].single().asText()}")
        val details = central["combo"]["items"].associateBy { it.uid("component_product_id") }
        assertEquals(largeSku, details.getValue(variantId).uid("component_sku_id"))
        assertEquals(2, details.getValue(variantId)["quantity"].asInt())
        assertEquals(350, details.getValue(variantId)["extra_minor"].asInt())
        assertTrue(details.getValue(fixedId)["component_sku_id"].isNull)
        assertEquals(150, central["option_groups"].single()["items"].single()["extra_minor"].asInt())
        assertEquals(1, db.queryForObject("SELECT count(*) FROM product WHERE recognition_task_id=?", Int::class.java, work.task))
        assertEquals(3, db.queryForObject("SELECT count(*) FROM recognition_review_audit WHERE action='attach_add_on' AND item_id IN (?,?,?)",
            Int::class.java, combo, addOn, another))
        recognitionCall("PUT", "$path/$combo", ReviewAction(version + 2, "delete"), 400)
        val after = recognitionCall("GET", path)
        assertEquals("saved", after["items"].first { it.uid("id") == addOn }["state"].asText())
        assertEquals(central, call("GET", "/products/${saved["productIds"].single().asText()}"))
    }

    @ParameterizedTest
    @CsvSource("defer,deferred,171", "unreadable,unreadable,172", "delete,deleted,173")
    fun `host transitions release all scoped draft add ons by source ID`(action: String, state: String, seed: Int) {
        val path = addOnLifecycleReview(seed)
        fun rows() = recognitionCall("GET", path)["items"].associateBy { it["normalized_name"].asText() }
        val originals = rows()
        val host = originals.getValue("生命周期主菜").uid("id")
        val another = originals.getValue("生命周期另一主菜").uid("id")
        val first = originals.getValue("生命周期海苔").uid("id")
        val second = originals.getValue("生命周期鹌鹑蛋").uid("id")
        val other = originals.getValue("生命周期芝士").uid("id")
        val centralSource = originals.getValue("生命周期脆片").uid("id")
        val central = create(ProductInput("生命周期中央主菜 $seed", billingUnit = "份", amountMinor = 1600))["product"].uid("id")
        val manual = ReviewOption("同名手工选项", 450)
        val hostEdit = ReviewEdit("已经核对主菜", unit = "份", amount = 3500,
            optionGroups = listOf(ReviewOptionGroup("加料", options = listOf(manual)),
                ReviewOptionGroup("手动汤底", options = listOf(ReviewOption("原味", 0)))))
        recognitionCall("PUT", "$path/$host", ReviewAction(1, "save", hostEdit))
        recognitionCall("POST", "$path/$first/add-on", ReviewAddOn(1, host, "review", "人工改名海苔", 230))
        recognitionCall("POST", "$path/$second/add-on", ReviewAddOn(1, host, "review", "人工改名鹌鹑蛋", null))
        recognitionCall("POST", "$path/$other/add-on", ReviewAddOn(1, another, "review", "另一个主菜的芝士", 200))
        val pending = ReviewAddOn(1, central, "central", "中央加料脆片", null)
        recognitionCall("POST", "$path/$centralSource/add-on", pending)
        val attached = rows()
        val editedHost = json.treeToValue(attached.getValue("生命周期主菜")["edit"], ReviewEdit::class.java)
        val renamed = editedHost.copy(optionGroups = editedHost.optionGroups.map { g -> g.copy(options = g.options.map {
            if (it.sourceItemId == first) it.copy(name = manual.name, extraMinor = 275) else it
        }) })
        val hostVersion = attached.getValue("生命周期主菜")["version"].asLong()
        recognitionCall("PUT", "$path/$host", ReviewAction(hostVersion, "save", renamed))
        assertEquals("saved", rows().getValue("生命周期海苔")["state"].asText())
        recognitionCall("PUT", "$path/$host", ReviewAction(hostVersion, action), 409)
        recognitionCall("PUT", "$path/$host", ReviewAction(hostVersion + 1, action), 404, secondToken)
        assertEquals("saved", rows().getValue("生命周期鹌鹑蛋")["state"].asText())
        recognitionCall("PUT", "$path/$host", ReviewAction(hostVersion + 1, action))
        recognitionCall("PUT", "$path/$host", ReviewAction(hostVersion + 1, action), 409)

        val after = rows()
        val cleanedHost = after.getValue("生命周期主菜")
        assertEquals(state, cleanedHost["state"].asText())
        assertEquals(hostEdit, json.treeToValue(cleanedHost["edit"], ReviewEdit::class.java))
        assertTrue(cleanedHost["relation_hints"].none { it["details"]?.has("sourceItemId") == true })
        listOf("生命周期海苔", "生命周期鹌鹑蛋").forEach { key ->
            val before = originals.getValue(key)
            val detached = after.getValue(key)
            assertEquals("draft", detached["state"].asText())
            assertEquals(3, detached["version"].asInt())
            assertTrue(detached["product_id"].isNull)
            listOf("raw_name", "source_regions", "source_spans", "candidates", "relation_hints").forEach { field ->
                assertEquals(before[field], detached[field], field)
            }
            val audit = db.queryForMap("""
                SELECT before_value->>'state' AS previous,after_value->>'state' AS next
                FROM recognition_review_audit WHERE item_id=? AND action='detach_add_on'
            """.trimIndent(), detached.uid("id"))
            assertEquals(mapOf("previous" to "saved", "next" to "draft"), audit)
        }
        val preserved = after.getValue("生命周期海苔")["edit"]
        assertEquals(manual.name, preserved["name"].asText())
        assertEquals(275, preserved["amount"].asInt())
        assertTrue(after.getValue("生命周期鹌鹑蛋")["edit"]["amount"].isNull)
        assertEquals(attached.getValue("生命周期另一主菜"), after.getValue("生命周期另一主菜"))
        assertEquals(attached.getValue("生命周期芝士"), after.getValue("生命周期芝士"))
        assertEquals(attached.getValue("生命周期脆片"), after.getValue("生命周期脆片"))
        assertTrue(after.getValue("生命周期脆片")["edit"]["amount"].isNull)
        assertTrue(call("GET", "/products/$central")["option_groups"].isEmpty)
        recognitionCall("POST", "$path/$centralSource/add-on", pending.copy(version = 2, extraMinor = 350))
        assertEquals(350, call("GET", "/products/$central")["option_groups"].single()["items"].single()["extra_minor"].asInt())
        val reattach = ReviewAddOn(3, another, "review", preserved["name"].asText(), preserved["amount"].asLong())
        recognitionCall("POST", "$path/$first/add-on", reattach)
        recognitionCall("POST", "$path/$first/add-on", reattach, 409)
        assertEquals(2, rows().getValue("生命周期另一主菜")["edit"]["optionGroups"].single()["options"].size())
    }

    @Test
    fun `concurrent host transitions detach each source once`() {
        val path = addOnLifecycleReview(174)
        val initial = recognitionCall("GET", path)["items"]
        val host = initial[0].uid("id")
        val source = initial[2].uid("id")
        recognitionCall("POST", "$path/$source/add-on", ReviewAddOn(1, host, "review", "并发来源", 200))
        val ready = CountDownLatch(2)
        val start = CountDownLatch(1)
        val pool = Executors.newFixedThreadPool(2)
        try {
            val responses = listOf("defer", "delete").map { action -> pool.submit<Int> {
                ready.countDown()
                check(start.await(5, TimeUnit.SECONDS))
                http.perform(request(HttpMethod.PUT, "/api/v1/recognition$path/$host")
                    .header("Authorization", "Bearer $token").contentType("application/json")
                    .content(json.writeValueAsString(ReviewAction(2, action)))).andReturn().response.status
            } }
            assertTrue(ready.await(5, TimeUnit.SECONDS))
            start.countDown()
            assertEquals(listOf(200, 409), responses.map { it.get(15, TimeUnit.SECONDS) }.sorted())
        } finally {
            start.countDown()
            pool.shutdownNow()
        }
        val review = recognitionCall("GET", path)["items"]
        assertTrue(review[0]["edit"]["optionGroups"].isEmpty)
        assertEquals("draft", review[2]["state"].asText())
        assertEquals(3, review[2]["version"].asInt())
        assertEquals(1L, db.queryForMap("SELECT count(*) AS total FROM recognition_review_audit WHERE item_id=? AND action='detach_add_on'", source)["total"])
    }

    @Test
    fun `legacy sources are recovered from audited insertion and never matched by text`() {
        val path = addOnLifecycleReview(175)
        val initial = recognitionCall("GET", path)["items"]
        val provenHost = initial[0].uid("id")
        val changedHost = initial[1].uid("id")
        val first = initial[2].uid("id")
        val second = initial[3].uid("id")
        listOf(provenHost to first, changedHost to second).forEach { (host, source) ->
            recognitionCall("POST", "$path/$source/add-on", ReviewAddOn(1, host, "review", "旧版加料", 200))
            db.update("""
                UPDATE recognition_review_item SET edit=edit #- '{optionGroups,0,options,0,sourceItemId}' #- '{optionGroups,0,generatedForAddOns}' WHERE id=?
            """.trimIndent(), host)
            db.update("""
                UPDATE recognition_review_audit SET after_value=after_value
                  #- '{edit,optionGroups,0,options,0,sourceItemId}' #- '{edit,optionGroups,0,generatedForAddOns}'
                WHERE item_id=? AND action='attach_add_on'
            """.trimIndent(), host)
        }
        val before = recognitionCall("GET", path)["items"]
        assertEquals(first, before[0]["edit"]["optionGroups"].single()["options"].single().uid("sourceItemId"))
        val edited = ReviewEdit("生命周期另一主菜", optionGroups = listOf(
            ReviewOptionGroup("加料", options = listOf(ReviewOption("旧草稿中的手工替换", 900)))))
        recognitionCall("PUT", "$path/$changedHost", ReviewAction(2, "save", edited))
        recognitionCall("PUT", "$path/$provenHost", ReviewAction(2, "defer"))
        recognitionCall("PUT", "$path/$changedHost", ReviewAction(3, "defer"))
        val after = recognitionCall("GET", path)["items"]
        assertTrue(after[0]["edit"]["optionGroups"].isEmpty)
        assertEquals(edited, json.treeToValue(after[1]["edit"], ReviewEdit::class.java))
        assertEquals(listOf("draft", "draft"), (2..3).map { after[it]["state"].asText() })
    }

    private fun addOnLifecycleReview(seed: Int): String {
        val (work, _) = semanticPageWork(seed)
        val names = listOf("生命周期主菜", "生命周期另一主菜", "生命周期海苔", "生命周期鹌鹑蛋", "生命周期芝士", "生命周期脆片")
        val spans = names.mapIndexed { i, name -> word(name, .05, .15 + i * .12) } + word("加2元", .72, .39)
        val page = requireNotNull(recognition.prepareSemantic(work, OcrReply(null, "{}", spans), SemanticRoute("fixture", QWEN_MENU_MODEL)))
        val ids = page.regions.map { it.id.toString() }
        val wire = json.writeValueAsString(mapOf("contract_version" to SEMANTIC_CONTRACT, "unassigned_region_ids" to emptyList<String>(),
            "items" to names.indices.map { i -> mapOf("name_region_ids" to listOf(ids[i]), "sales_hint" to if (i < 2) "fixed" else "add_on",
                "category_region_id" to null, "price_candidates" to if (i == 2) listOf(mapOf("region_id" to ids.last(),
                    "role" to "add_on", "spec_region_ids" to emptyList<String>())) else emptyList<Map<String, Any>>(),
                "combo_components" to emptyList<String>(), "option_groups" to emptyList<String>(), "uncertainties" to emptyList<String>()) }))
        recognition.finishSemantic(work, page, SemanticResult("succeeded", output =
            SemanticContract(json).validate(wire, page, page.regions.map { it.id }.toSet())))
        return "/${work.task}/review"
    }

    @Test
    fun denseReviewKeepsAllThreeColumnsAnUnpricedDishAndUnassignedEvidence() {
        val (work) = semanticPageWork(170)
        val reply = denseReply()
        recognition.complete(work, reply, null)
        val review = recognitionCall("GET", "/${work.task}/review")
        val items = review["items"].associateBy { it["normalized_name"].asText() }
        assertEquals(49, review["items"].size())
        assertEquals(49, items.size)
        for (index in 0 until 48) {
            val row = items.getValue("合成菜品${index + 1}")
            assertEquals((10L + index) * 100, row["candidates"].single()["amount_minor"].asLong())
            assertEquals((10L + index) * 100, row["edit"]["amount"].asLong())
        }
        val unpriced = items.getValue("清蒸豆腐")
        assertEquals("draft", unpriced["state"].asText())
        assertTrue(unpriced["candidates"].isEmpty)
        assertTrue(unpriced["edit"].path("amount").asText(null) == null)
        assertEquals("清蒸豆腐", unpriced["source_spans"].single()["raw_text"].asText())
        assertEquals(listOf("跨多行无法归属"), review["unassigned_spans"].map { it["raw_text"].asText() })
        val saved = db.queryForList("SELECT raw_text FROM recognition_region WHERE page_id=? ORDER BY reading_order",
            String::class.java, work.page)
        assertEquals(reply.regions.map { it.text }, saved)
        recognitionCall("GET", "/${work.task}/review", status = 404, bearer = secondToken)
    }

    @Test
    fun malformedDenseMappingFallsBackToOriginalEvidenceWithoutDuplicateCandidates() {
        val (work) = semanticPageWork(171)
        val regions = listOf(word("合成炒饭", .08, .25), word("13元", .60, .25), word("合成炒饭", .08, .25))
            .mapIndexed { index, region -> region.copy(readingOrder = index + 1) }
        val layout = json.readTree("""{"priceAnchoredRows":true,"originalRegionCount":2,"denseRows":[[3,2],[3,2]]}""")
        recognition.complete(work, OcrReply(null, "{}", regions, layout), null)
        val item = recognitionCall("GET", "/${work.task}/review")["items"].single()
        assertEquals("合成炒饭", item["normalized_name"].asText())
        assertEquals(1300, item["candidates"].single()["amount_minor"].asInt())
        assertEquals(3, db.queryForObject("SELECT count(*) FROM recognition_region WHERE page_id=?", Int::class.java, work.page))
    }

    @ParameterizedTest
    @CsvSource("general,172", "details,173")
    fun cancellationAfterFirstSemanticBatchStopsNextRequest(flow: String, seed: Int) {
        val (work) = semanticPageWork(seed)
        val reply = denseReply()
        val page = requireNotNull(recognition.prepareSemantic(work, reply, SemanticRoute("qwen", QWEN_MENU_MODEL)))
        val semantic = RecognitionSemantic(json, MockEnvironment())
        var calls = 0
        val canSend = {
            if (calls == 1) recognitionCall("POST", "/${work.task}/cancel")
            recognition.canSendSemantic(work)
        }
        assertTrue(recognition.canSendSemantic(work))
        val infer: (Map<String, Any>) -> SemanticCall = {
            calls++
            assertEquals(1, calls, "The second batch must never reach the transport")
            SemanticCall(requestId = "synthetic-first-batch", content = if (flow == "details") """{"products":[]}"""
                else """{"contract_version":"$SEMANTIC_CONTRACT","items":[],"unassigned_region_ids":[]}""")
        }
        val result = if (flow == "details") {
            val anchored = requireNotNull(recognition.replayPriceAnchoredOutput(work, page))
            assertEquals(49, anchored.dishes.size)
            assertEquals(listOf(page.regions[48].id), anchored.unassigned)
            semantic.enrichAnchored(anchored, canSend, infer)
        } else semantic.runBatches(page, page.regions, canSend, infer)
        assertEquals(1, calls)
        assertFalse(recognition.canSendSemantic(work))
        assertEquals(2, result.batches.size)
        assertEquals("synthetic-first-batch", result.batches[0].requestId)
        assertNull(result.batches[0].error)
        assertNull(result.batches[1].requestId)
        assertEquals("SEMANTIC_TASK_INACTIVE", result.batches[1].error)
        recognition.finishSemantic(work, page, result)
        assertEquals("canceled", db.queryForObject("SELECT status FROM recognition_semantic_attempt WHERE page_id=?",
            String::class.java, work.page))
        assertTrue(recognitionCall("GET", "/${work.task}/review")["items"].isEmpty)
    }

    private fun denseReply(): OcrReply {
        val prices = (0 until 48).map { index ->
            word("${10 + index}元", .19 + index / 16 * .31, .20 + index % 16 * .04)
        }
        val originals = prices + listOf(word("跨多行无法归属", .36, .62), word("清蒸豆腐", .05, .84))
        val names = (0 until 48).map { index ->
            word("合成菜品${index + 1}", .05 + index / 16 * .31, .20 + index % 16 * .04)
        }
        val regions = (originals + names).mapIndexed { index, region -> region.copy(readingOrder = index + 1) }
        val layout = json.valueToTree<JsonNode>(mapOf("priceAnchoredRows" to true, "originalRegionCount" to originals.size,
            "denseRows" to (prices.indices.map { listOf(originals.size + it + 1, it + 1) } + listOf(listOf(originals.size)))))
        return OcrReply("dense-synthetic", "{}", regions, layout)
    }

    @Test
    fun interruptedSemanticWorkKeepsEvidenceAndFallsBackOnce() {
        val (work, provider) = semanticPageWork(161)
        val input = OcrReply(null, "{}", listOf(word("测试回退菜名", .05,.2), word("12元/份", .60,.2)))
        val page = requireNotNull(recognition.prepareSemantic(work, input, SemanticRoute("qwen", QWEN_MENU_MODEL)))
        db.update("UPDATE recognition_page SET lease_until=now()-interval '1 second' WHERE id=?", work.page)
        val resumed = requireNotNull(recognition.claim(provider))
        assertNotEquals(work.claim, resumed.claim)
        val stored = requireNotNull(recognition.interruptedSemantic(resumed))
        assertEquals(page.regions.map { it.id }, stored.regions.map { it.id })
        recognition.finishSemantic(work, page, SemanticResult("fallback"))
        recognition.finishSemantic(resumed, stored, SemanticResult("fallback", SemanticCall(error = "SEMANTIC_INTERRUPTED")))
        val result = recognitionCall("GET", "/${work.task}/review")
        assertEquals("fallback", result["pages"].single()["semantic_status"].asText())
        assertEquals("SEMANTIC_INTERRUPTED", result["pages"].single()["semantic_error"].asText())
        assertEquals(1200L, result["items"].single()["candidates"].single()["amount_minor"].asLong())
        assertEquals(1, db.queryForObject("SELECT count(*) FROM recognition_semantic_attempt WHERE page_id=?", Int::class.java, work.page))
        assertEquals(1, db.queryForObject("SELECT count(*) FROM recognition_ocr_attempt WHERE page_id=?", Int::class.java, work.page))
    }

    @Test
    fun partialCupPriceStaysAttachedToItsOwnSku() {
        val (work) = semanticPageWork(177)
        val page = requireNotNull(recognition.prepareSemantic(work, OcrReply("cup-ocr", "{}", listOf(
            word("测试奶茶", .04, .20), word("小杯(约450ml)9元.大杯(约850ml)", .35, .20),
        )), SemanticRoute("fixture", QWEN_MENU_MODEL)))
        val ids = page.regions.map { it.id.toString() }
        val wire = json.writeValueAsString(mapOf("contract_version" to SEMANTIC_CONTRACT,
            "items" to listOf(mapOf("name_region_ids" to listOf(ids[0]), "category_region_id" to null,
                "sales_hint" to "variant", "price_candidates" to listOf(mapOf("region_id" to ids[1],
                    "role" to "sale", "spec_region_ids" to emptyList<String>())),
                "combo_components" to emptyList<String>(), "option_groups" to emptyList<String>(),
                "uncertainties" to emptyList<String>())), "unassigned_region_ids" to emptyList<String>()))
        val validated = SemanticContract(json).validate(wire, page, page.regions.map { it.id }.toSet())
        recognition.finishSemantic(work, page, SemanticResult("succeeded", SemanticCall(wire), 23, validated))
        val row = recognitionCall("GET", "/${work.task}/review")["items"].single()
        val skus = row["edit"]["skus"]
        assertEquals(listOf("小杯(约450ml)", "大杯(约850ml)"), skus.map { it["name"].asText() })
        assertEquals(listOf("小杯", "大杯"), skus.map { it["unit"].asText() })
        assertEquals(900L, skus[0]["amount"].asLong())
        assertTrue(skus[1]["amount"].isNull)
        assertTrue(skus[1]["candidateId"].isNull)
        assertFalse(row["bulk_ready"].asBoolean())
        val edit = json.treeToValue(row["edit"], ReviewEdit::class.java)
        val confirmed = recognitionCall("PUT", "/${work.task}/review/${row.uid("id")}",
            ReviewAction(row["version"].asLong(), "confirm", edit.copy(skus = edit.skus.map { it.copy(confirmed = true) })))
        val item = confirmed["items"].single()
        val receipt = recognitionCall("POST", "/${work.task}/save",
            ReviewBatch(listOf(ReviewSelection(item.uid("id"), item["version"].asLong()))))
        val product = call("GET", "/products/${receipt["productIds"][0].asText()}")
        assertEquals(2, product["skus"].size())
        val prices = product["reference_prices"].associateBy { it["billing_unit"].asText() }
        assertEquals(900L, prices.getValue("小杯")["amount_minor"].asLong())
        assertTrue(prices.getValue("大杯")["amount_minor"].isNull)
    }

    @Test
    fun `prefills recognized product details and confirms a batch with one replay-safe save`() {
        val (work) = semanticPageWork(77)
        recognition.complete(work, OcrReply("bulk-fixture", "{}", listOf(
            word("芝士咖喱牛肉披萨9英寸", .05, .25), word("29元", .63, .25),
            word("瓶装饮料500ml", .05, .40), word("9元", .63, .40),
            word("无价炒面", .05, .55),
        )), null)
        val rows = recognitionCall("GET", "/${work.task}/review")["items"]
        assertEquals(3, rows.size())
        assertTrue(rows.all { it["bulk_ready"].asBoolean() })
        val pizza = rows.first()
        assertEquals(2900, pizza["edit"]["amount"].asInt())
        assertEquals("份", pizza["edit"]["unit"].asText())
        assertEquals("9英寸", pizza["edit"]["details"]["portion"].asText())
        assertTrue(pizza["edit"]["details"]["ingredients"].asText().contains("面粉"))
        assertEquals("瓶", rows[1]["edit"]["unit"].asText())
        assertTrue(rows[2]["edit"]["draftOnly"].asBoolean())
        assertTrue(rows[2]["edit"]["amount"].isNull)
        val batch = ReviewBatch(rows.map { ReviewSelection(it.uid("id"), it["version"].asLong()) }, confirmAndSave = true)
        val receipt = recognitionCall("POST", "/${work.task}/save", batch)
        assertEquals(receipt, recognitionCall("POST", "/${work.task}/save", batch))
        val product = call("GET", "/products/${receipt["productIds"][0].asText()}")
        assertEquals("9英寸", product["product"]["portion_description"].asText())
        assertTrue(product["product"]["ingredients"].asText().contains("牛肉"))
        val updated = call("PUT", "/products/${receipt["productIds"][0].asText()}",
            ProductInput("芝士咖喱牛肉披萨9英寸", description = "商家自填说明", billingUnit = "份", amountMinor = 2900,
                expectedVersion = product["product"]["version"].asLong()))
        assertEquals("商家自填说明", updated["product"]["description"].asText())
        assertEquals("9英寸", updated["product"]["portion_description"].asText())
        val draft = call("GET", "/products/${receipt["productIds"][2].asText()}")
        assertEquals("draft", draft["product"]["state"].asText())
    }

    @Test
    fun `batch categories keep legacy memberships and include saved combos`() {
        val original = call("POST", "/categories", CategoryInput("批量验收原分类"), 201).uid("id")
        val added = call("POST", "/categories", CategoryInput("批量验收新增分类"), 201).uid("id")
        val dish = create(ProductInput("分类验收菜品", original, billingUnit = "份", amountMinor = 1200))["product"].uid("id")
        val combo = create(ProductInput("分类验收套餐", billingUnit = "套", amountMinor = 2200,
            structure = SalesStructureInput(combo = ComboInput("验收双份套餐",
                listOf(ComboItemInput(productId = dish, quantity = BigDecimal("2"), extraMinor = 0))))))["product"].uid("id")
        val originalCombo = call("GET", "/products/$combo")["combo"]
        val route = "/categories/$added/products"
        call("POST", route, CategoryProductsInput(listOf(dish, UUID.randomUUID())), 400)
        assertTrue(call("GET", "?categoryId=$added")["products"].isEmpty)
        val batch = CategoryProductsInput(listOf(dish, combo))
        assertEquals(2, call("POST", route, batch)["added"].asInt())
        val repeated = call("POST", route, batch)
        assertEquals(0, repeated["added"].asInt())
        assertEquals(2, repeated["alreadyAssigned"].asInt())
        val filtered = call("GET", "?categoryId=$added")["products"]
        assertEquals(setOf(dish, combo), filtered.map { it.uid("id") }.toSet())
        assertTrue(filtered.first { it.uid("id") == combo }["is_combo"].asBoolean())
        assertEquals(listOf(dish), call("GET", "?categoryId=$original")["products"].map { it.uid("id") })
        val dishDetail = call("GET", "/products/$dish")
        assertEquals(original, dishDetail["product"].uid("category_id"))
        assertEquals(setOf(original, added), dishDetail["categories"].map { it.uid("id") }.toSet())
        val comboDetail = call("GET", "/products/$combo")
        assertEquals(listOf(added), comboDetail["categories"].map { it.uid("id") })
        assertEquals(originalCombo, comboDetail["combo"])
        assertEquals(2, call("GET", "/categories").first { it.uid("id") == added }["product_count"].asInt())
        assertEquals(1, db.queryForObject("""
            SELECT count(*) FROM menu_revision WHERE menu_id=? AND id=(SELECT saved_revision_id FROM master_menu WHERE id=?)
                AND snapshot->'product_categories' @> CAST(? AS jsonb)
        """.trimIndent(), Int::class.java, menu, menu,
            json.writeValueAsString(listOf(
                mapOf("category_id" to original, "product_id" to dish),
                mapOf("category_id" to added, "product_id" to dish),
                mapOf("category_id" to added, "product_id" to combo),
            ))))
    }

    @Test
    fun `batch category rejects another merchant product without partial writes or disclosure`() {
        val category = call("POST", "/categories", CategoryInput("租户隔离目标分类"), 201).uid("id")
        val local = create(ProductInput("允许分类的本店菜品"))["product"].uid("id")
        val foreignName = "其他商家的有效菜品"
        val foreign = call("POST", "/products", ProductInput(foreignName), 201, otherToken)["product"].uid("id")
        val before = categoryWriteState(category, local, foreign)
        val route = "/categories/$category/products"

        val rejected = call("POST", route, CategoryProductsInput(listOf(local, foreign)), 400)
        val missing = call("POST", route, CategoryProductsInput(listOf(local, UUID.randomUUID())), 400)
        assertEquals(missing, rejected)
        assertFalse(rejected.toString().contains(foreignName))
        assertFalse(rejected.toString().contains(foreign.toString()))
        assertEquals(before, categoryWriteState(category, local, foreign))
    }

    @Test
    fun `batch category rejects a valid category from another store`() {
        val category = call("POST", "/categories", CategoryInput("第二门店有效分类"), 201, secondToken).uid("id")
        val product = create(ProductInput("当前门店的隔离验证菜品"))["product"].uid("id")
        val before = categoryWriteState(category, product)

        val rejected = call("POST", "/categories/$category/products", CategoryProductsInput(listOf(product)), 404)
        assertEquals("MENU_RECORD_NOT_FOUND", rejected.path("code").asText())
        assertEquals(before, categoryWriteState(category, product))
    }

    @Test
    fun `batch category denies writes by a read only menu member`() {
        val category = call("POST", "/categories", CategoryInput("只读权限验证分类"), 201).uid("id")
        val product = create(ProductInput("只读权限验证菜品"))["product"].uid("id")
        assertTrue(call("GET", "/categories", token = readerToken).any { it.uid("id") == category })
        val before = categoryWriteState(category, product)

        val rejected = call("POST", "/categories/$category/products", CategoryProductsInput(listOf(product)), 403, readerToken)
        assertEquals("MENU_READ_ONLY", rejected.path("code").asText())
        assertEquals(before, categoryWriteState(category, product))
    }

    @Test
    fun `central product writes one current record across categories with a blank default SKU price`() {
        val left = call("POST", "/categories", CategoryInput("中央商品验证一类"), 201).uid("id")
        val right = call("POST", "/categories", CategoryInput("中央商品验证二类"), 201).uid("id")
        val start = db.queryForObject("SELECT count(*) FROM menu_revision WHERE menu_id=?", Int::class.java, menu)
        val input = ProductInput("中央商品待补价", currentOnly = true, categoryIds = listOf(left, right))
        val first = create(input)
        val id = first["product"].uid("id")
        assertEquals(id, first["default_sku"].uid("id"))
        assertTrue(first["default_sku"]["billing_unit"].isNull)
        assertTrue(first["reference_prices"].single()["amount_minor"].isNull)
        val changed = call("PUT", "/products/$id", input.copy(name = "中央商品改名",
            expectedVersion = first["product"]["version"].asLong()))
        assertEquals(setOf(left, right), changed["categories"].map { it.uid("id") }.toSet())
        listOf(left, right).forEach { category ->
            val row = call("GET", "?categoryId=$category")["products"].single { it.uid("id") == id }
            assertEquals("中央商品改名", row["name"].asText())
            assertTrue(row["amount_minor"].isNull)
        }
        assertEquals(start, db.queryForObject("SELECT count(*) FROM menu_revision WHERE menu_id=?", Int::class.java, menu))
    }

    @Test
    fun `grouped combo and default add on preserve relations and block removal of referenced SKU`() {
        val ready = create(ProductInput("套餐组成规格", currentOnly = true, mode = "variant",
            skus = listOf(SkuInput(name = "单份", billingUnit = "份", amountMinor = 800L))))
        val component = ready["product"].uid("id")
        val sku = ready["skus"].single().uid("id")
        val food = create(ProductInput("套餐组成饮料", billingUnit = "杯", amountMinor = 500L))["product"].uid("id")
        val combo = ComboInput("套餐组验证", listOf(
            ComboItemInput(productId = component, skuId = sku, quantity = BigDecimal.ONE, extraMinor = 0L,
                groupKey = "fixed", defaultSelected = true),
            ComboItemInput(productId = food, quantity = BigDecimal.ONE, extraMinor = 200L, groupKey = "optional"),
        ), listOf(ComboGroupInput(key = "fixed", name = "主食", kind = "fixed", minSelect = 1, maxSelect = 1),
            ComboGroupInput(key = "optional", name = "饮料", kind = "optional", minSelect = 0, maxSelect = 1)))
        val options = listOf(OptionGroupInput(name = "加料", minSelect = 0, maxSelect = 1,
            items = listOf(OptionInput(name = "加蛋", extraMinor = 250L, defaultSelected = true))))
        val saved = create(ProductInput("中央套餐组", billingUnit = "份", amountMinor = 1800L, currentOnly = true,
            structure = SalesStructureInput(combo, options)))
        val id = saved["product"].uid("id")
        val persisted = call("GET", "/products/$id")
        val groupIds = persisted["combo"]["groups"].map { it.uid("id") }.toSet()
        assertEquals(2, groupIds.size)
        assertEquals(groupIds, persisted["combo"]["items"].map { it.uid("group_id") }.toSet())
        assertEquals(sku, persisted["combo"]["items"].single { it["default_selected"].asBoolean() }.uid("component_sku_id"))
        assertEquals(250L, persisted["option_groups"].single()["items"].single()["extra_minor"].asLong())
        assertTrue(persisted["option_groups"].single()["items"].single()["default_selected"].asBoolean())
        call("PUT", "/products/$component", ProductInput("套餐组成规格", currentOnly = true,
            billingUnit = "份", amountMinor = 800L, expectedVersion = ready["product"]["version"].asLong()), 409)
        call("POST", "/products/$component/archive", ArchiveInput(ready["product"]["version"].asLong()), 409)
        val partial = create(ProductInput("可待完善规格", mode = "variant", currentOnly = true,
            skus = listOf(SkuInput(name = "小份"))))
        assertTrue(partial["skus"].single()["billing_unit"].isNull)
        assertTrue(partial["reference_prices"].single()["amount_minor"].isNull)

        val left = call("POST", "/categories", mapOf("name" to "菜单复制分类甲"), 201).uid("id")
        val right = call("POST", "/categories", mapOf("name" to "菜单复制分类乙"), 201).uid("id")
        for (category in listOf(left, right)) {
            call("POST", "/categories/$category/products", CategoryProductsInput(listOf(id)))
        }
        val image = photo(226).second
        val photo = response(request(HttpMethod.POST, "/api/v1/menu/products/$id/photos")
            .contentType("image/png").content(image), 200, token)["photos"].single().uid("id")
        val copyPath = "/api/v1/menus/$menu/copy"
        response(request(HttpMethod.POST, copyPath), 403, readerToken)
        response(request(HttpMethod.POST, copyPath), 404, otherToken)
        val copiedMenu = response(request(HttpMethod.POST, copyPath), 201, token).uid("id")
        assertNotEquals(menu, copiedMenu)
        val copied = call("GET", "?menuId=$copiedMenu")["products"].associateBy { it["name"].asText() }
        val copyId = copied.getValue("中央套餐组").uid("id")
        assertNotEquals(id, copyId)
        val copiedMeal = call("GET", "/products/$copyId?menuId=$copiedMenu")
        assertEquals(setOf("菜单复制分类甲", "菜单复制分类乙"), copiedMeal["categories"].map { it["name"].asText() }.toSet())
        assertTrue(copiedMeal["categories"].none { it.uid("id") in listOf(left, right) })
        val copiedPart = copiedMeal["combo"]["items"].single { it["default_selected"].asBoolean() }
        val copiedComponent = copied.getValue("套餐组成规格").uid("id")
        assertEquals(copiedComponent, copiedPart.uid("component_product_id"))
        assertNotEquals(sku, copiedPart.uid("component_sku_id"))
        assertEquals(call("GET", "/products/$copiedComponent?menuId=$copiedMenu")["skus"].single().uid("id"),
            copiedPart.uid("component_sku_id"))
        assertTrue(copiedMeal["option_groups"].single()["items"].single()["default_selected"].asBoolean())
        val copiedPhoto = copiedMeal["photos"].single().uid("id")
        assertNotEquals(photo, copiedPhoto)
        val reply = http.perform(request(HttpMethod.GET, "/api/v1/menu/products/$copyId/photos/$copiedPhoto")
            .param("menuId", copiedMenu.toString()).header("Authorization", "Bearer $token")).andReturn().response
        assertEquals(200, reply.status)
        assertArrayEquals(image, reply.contentAsByteArray)
        val copiedPending = copied.getValue("可待完善规格").uid("id")
        assertTrue(call("GET", "/products/$copiedPending?menuId=$copiedMenu")["reference_prices"].single()["amount_minor"].isNull)
    }

    @Test
    fun `product images are isolated and keep cover order after rereading`() {
        val product = create(ProductInput("图片归属校验"))["product"].uid("id")
        val another = create(ProductInput("其他菜品无图"))["product"].uid("id")
        val path = "/api/v1/menu/products/$product/photos"
        fun upload(image: ByteArray) = response(request(HttpMethod.POST, path)
            .contentType("image/png").content(image), 200, token)["photos"]
        val (_, first) = photo(213)
        val (_, second) = photo(214)
        val main = upload(first).single().uid("id")
        assertEquals(main, upload(first).single().uid("id"))
        val secondary = upload(second).last().uid("id")
        response(request(HttpMethod.POST, path).contentType("image/png").content(byteArrayOf(1,2,3)), 400, token)
        val order = call("PUT", "/products/$product/photos", PhotoOrder(listOf(secondary, main)))
        assertEquals(secondary, order["photos"].first().uid("id"))
        assertEquals(secondary, call("GET", "/products/$product")["photos"].first().uid("id"))
        assertTrue(call("GET", "/products/$another")["photos"].isEmpty)
        val reply = http.perform(request(HttpMethod.GET, "$path/$secondary")
            .header("Authorization", "Bearer $token")).andReturn().response
        assertEquals(200, reply.status)
        assertTrue(second.contentEquals(reply.contentAsByteArray))
        response(request(HttpMethod.GET, "$path/$secondary"), 404, otherToken)
        response(request(HttpMethod.GET, "/api/v1/menu/products/$another/photos/$secondary"), 404, token)
        val remaining = call("DELETE", "/products/$product/photos/$secondary")
        assertEquals(main, remaining["photos"].single().uid("id"))
    }

    private fun categoryWriteState(category: UUID, vararg products: UUID) = buildList {
        addAll(db.queryForList("SELECT to_jsonb(l)::text FROM product_category_link l WHERE category_id=? ORDER BY product_id",
            String::class.java, category))
        products.forEach { product ->
            addAll(db.queryForList("SELECT to_jsonb(l)::text FROM product_category_link l WHERE product_id=? ORDER BY category_id",
                String::class.java, product))
            addAll(db.queryForList("SELECT to_jsonb(p)::text FROM product p WHERE id=?", String::class.java, product))
        }
        addAll(db.queryForList("SELECT id::text FROM menu_revision WHERE menu_id IN (?,?,?) ORDER BY id",
            String::class.java, menu, secondMenu, otherMenu))
    }

    private fun semanticPageWork(seed: Int): Pair<RecognitionPageWork, OcrIdentity> {
        val session = UUID.randomUUID()
        val (image, bytes) = photo(seed)
        importCall("PUT", "/$session", ImportManifest(listOf(image)))
        putPhoto(session, image, bytes)
        val task = recognitionCall("PUT", "/imports/$session")["task"].uid("id")
        val provider = OcrIdentity("semantic-local-$seed", "1", "fixture")
        db.update("UPDATE recognition_task SET status='queued',provider_name=?,engine_version=?,provider_kind=? WHERE id=?",
            provider.name, provider.version, provider.kind, task)
        return requireNotNull(recognition.claim(provider)) to provider
    }

    private fun root(case: Int) = cases.first { it["id"].asInt() == case }["root_id"].asText()
    private fun record(entity: String, id: String) = entities[entity].first { it["id"].asText() == id }
    private fun priceFor(product: String, sku: String?) = entities["ReferencePrice"].first {
        it["product_id"].asText() == product && it["sku_id"].asText(null) == sku
    }
    private fun create(input: ProductInput) = call("POST", "/products", input, 201)
    private fun search(q: String) = response(request(HttpMethod.GET, "/api/v1/menu").param("q", q), 200, token)

    private fun call(verb: String, path: String, body: Any? = null, status: Int = 200, token: String? = Companion.token): JsonNode {
        val segments = path.split('?', limit = 2)
        val req = request(HttpMethod.valueOf(verb), "/api/v1/menu" + segments[0])
        if (segments.size == 2) {
            val query = segments[1].split('=', limit = 2)
            req.param(query[0], query[1])
        }
        if (body != null) req.contentType("application/json").content(if (body is String) body else json.writeValueAsString(body))
        return response(req, status, token)
    }

    private fun response(req: org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder,
        status: Int, token: String?): JsonNode {
        if (token != null) req.header("Authorization", "Bearer $token")
        val response = http.perform(req).andReturn().response
        val body = response.getContentAsString(Charsets.UTF_8)
        assertEquals(status, response.status, body)
        return if (body.isBlank()) json.createObjectNode() else json.readTree(body)
    }

    companion object {
        private val uuidPattern = Regex("[0-9a-f]{8}-(?:[0-9a-f]{4}-){3}[0-9a-f]{12}")
        private val ids = mutableMapOf<String, UUID>()
        private fun id(original: String) = ids.getOrPut(original) { UUID.randomUUID() }
        private val merchant = id("00000000-0000-4000-8000-000000000001")
        private val actor = id("00000000-0000-4000-8000-000000000003")
        private val store = id("00000000-0000-4000-8000-000000000004")
        private val menu = id("00000000-0000-4000-8000-000000000005")
        private val token = UUID.randomUUID().toString()
        private val secondToken = UUID.randomUUID().toString()
        private val otherToken = UUID.randomUUID().toString()
        private val readerToken = UUID.randomUUID().toString()
        private val secondStore = UUID.randomUUID()
        private val secondMenu = UUID.randomUUID()
        private val otherMerchant = UUID.randomUUID()
        private val otherActor = UUID.randomUUID()
        private val otherStore = UUID.randomUUID()
        private val otherMenu = UUID.randomUUID()
        private val readerActor = UUID.randomUUID()
        private val importRoot = Files.createTempDirectory("menu-import-integration-")

        @JvmStatic
        @DynamicPropertySource
        fun properties(registry: DynamicPropertyRegistry) {
            registry.add("menu.database.enabled") { true }
            registry.add("menu.import.enabled") { true }
            registry.add("menu.recognition.enabled") { true }
            registry.add("MENU_IMPORT_STORAGE_ROOT") { importRoot.toString() }
            registry.add("MENU_DB_URL") { System.getenv("MENU_CENTRAL_TEST_DB_URL") }
            registry.add("MENU_DB_USER") { "menu_bootstrap" }
            registry.add("MENU_DB_PASSWORD") { System.getenv("MENU_DB_PASSWORD") ?: error("Set the isolated test DB password.") }
            registry.add("MENU_DEV_SESSIONS") { listOf(
                session(token, actor, store, menu), session(secondToken, actor, secondStore, secondMenu),
                session(otherToken, otherActor, otherStore, otherMenu), session(readerToken, readerActor, store, menu),
            ).joinToString(",", "[", "]") }
        }

        private fun session(token: String, actor: UUID, store: UUID, menu: UUID) =
            """{"token":"$token","actorId":"$actor","storeId":"$store","menuId":"$menu"}"""
    }
}
