package com.menuapp.backend.menu

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate
import org.springframework.stereotype.Repository
import java.util.UUID

@Repository
@ConditionalOnProperty(name = ["menu.database.enabled"], havingValue = "true")
internal class MenuRepository(val db: NamedParameterJdbcTemplate, private val json: ObjectMapper) {
    fun rows(sql: String, args: Map<String, Any?>): List<JsonNode> =
        db.query(sql, args) { rs, _ -> json.readTree(rs.getString(1)) }

    fun menu(scope: MenuScope, lock: Boolean = false) =
        rows("SELECT to_jsonb(m) - 'current_editor_drafts' FROM master_menu m WHERE $scopeFilter AND id=:menu AND deleted_at IS NULL" +
            if (lock) " FOR UPDATE" else "", scope.parameters).singleOrNull() ?: missing()

    fun categories(scope: MenuScope, includeArchived: Boolean): List<JsonNode> = rows("""
        SELECT to_jsonb(c) || jsonb_build_object('product_count', (
            SELECT count(*) FROM product_category_membership m JOIN product p ON p.id=m.product_id
            WHERE m.merchant_id=c.merchant_id AND m.store_id=c.store_id AND m.menu_id=c.menu_id
              AND m.category_id=c.id AND p.state<>'archived'))
        FROM menu_category c WHERE $menuFilter AND (archived_at IS NULL OR :include)
        ORDER BY sort_order, created_at, id
    """.trimIndent(), scope.parameters + ("include" to includeArchived))

    fun category(scope: MenuScope, id: UUID): JsonNode =
        rows("SELECT to_jsonb(c) FROM menu_category c WHERE $menuFilter AND id=:id", scope.parameters + ("id" to id))
            .singleOrNull() ?: missing()

    fun products(scope: MenuScope, category: UUID?, query: String, includeArchived: Boolean): List<JsonNode> {
        val categoryFilter = if (category == null) "" else """
            AND EXISTS (SELECT 1 FROM product_category_membership m WHERE m.product_id=p.id AND m.category_id=:category)
        """.trimIndent()
        return rows("""
            SELECT to_jsonb(p) || jsonb_build_object(
                'mode', COALESCE(r.kind,'fixed'),
                'confirmed_portion_price', CASE WHEN r.kind='measured' AND r.confirmed_at IS NOT NULL
                    AND r.portion_sales_unit IS NOT NULL THEN r.portion_price_minor END,
                'category_name', c.name,
                'categories', $productCategories,
                 'photo_count', (SELECT count(*) FROM product_photo pp WHERE pp.product_id=p.id) + CASE WHEN $legacyPhotoPredicate AND NOT EXISTS (SELECT FROM product_photo pp WHERE pp.product_id=p.id) THEN 1 ELSE 0 END,
                'main_photo_id', COALESCE((SELECT id FROM product_photo pp WHERE pp.product_id=p.id ORDER BY position LIMIT 1),
                    CASE WHEN $legacyPhotoPredicate THEN p.id END),
                'is_combo', EXISTS (SELECT 1 FROM combo cb WHERE cb.product_id=p.id),
                'sku_count', metrics.sku_count,
                'amount_minor', metrics.min_price,
                'max_amount_minor', metrics.max_price,
                'price_pending', metrics.price_pending,
                'billing_unit', metrics.billing_unit)
            FROM product p
            LEFT JOIN menu_category c ON c.id=p.category_id
            LEFT JOIN LATERAL (
                SELECT kind,source_price_id,confirmed_at,portion_sales_unit,portion_price_minor FROM sale_rule WHERE product_id=p.id AND sku_id IS NULL
                    AND kind IN ('fixed','variant','measured')
                ORDER BY (kind='measured') DESC LIMIT 1
            ) r ON true
            LEFT JOIN LATERAL (
                SELECT count(*) FILTER (WHERE s.id IS NOT NULL) AS sku_count,
                    min(rp.amount_minor) FILTER (WHERE rp.status='confirmed') AS min_price,
                    max(rp.amount_minor) FILTER (WHERE rp.status='confirmed') AS max_price,
                    coalesce(bool_or(rp.status='pending'),false) AS price_pending,
                    CASE WHEN count(DISTINCT rp.billing_unit)=1 THEN min(rp.billing_unit) END AS billing_unit
                FROM reference_price rp
                LEFT JOIN product_sku s ON s.id=rp.sku_id AND s.active
                WHERE rp.merchant_id=p.merchant_id AND rp.store_id=p.store_id AND rp.product_id=p.id AND
                    ((COALESCE(r.kind,'fixed') IN ('fixed','measured') AND rp.sku_id IS NULL
                        AND (r.source_price_id IS NULL OR rp.id=r.source_price_id)) OR (r.kind='variant' AND s.id IS NOT NULL))
            ) metrics ON true
            WHERE p.merchant_id=:merchant AND p.store_id=:store AND p.menu_id=:menu
              AND (p.state<>'archived' OR :include) AND strpos(lower(p.name), lower(:query))>0 $categoryFilter
            ORDER BY c.sort_order NULLS LAST, p.name, p.id
        """.trimIndent(), scope.parameters + mapOf("include" to includeArchived, "query" to query, "category" to category))
    }

    fun product(scope: MenuScope, id: UUID): JsonNode =
        rows("SELECT to_jsonb(p) FROM product p WHERE $menuFilter AND id=:id", scope.parameters + ("id" to id))
            .singleOrNull() ?: missing()

    fun detail(scope: MenuScope, id: UUID): Map<String, Any?> {
        val args = scope.parameters + ("id" to id)
        val productWithCategories = rows("""
            SELECT jsonb_build_object('product',to_jsonb(p),'categories',$productCategories)
            FROM product p WHERE $menuFilter AND id=:id
        """.trimIndent(), args).singleOrNull() ?: missing()
        val product = productWithCategories["product"]
        val skuRows = rows("SELECT to_jsonb(s) FROM product_sku s WHERE $scopeFilter AND product_id=:id ORDER BY created_at,id", args)
        val skus = skuRows.filterNot { it.path("implicit_default").asBoolean() }
        val prices = rows("SELECT to_jsonb(p) FROM reference_price p WHERE $scopeFilter AND product_id=:id ORDER BY created_at,id", args)
        val rules = rows("""
            SELECT to_jsonb(r) || jsonb_build_object('portion_quantity',trim_scale(r.portion_quantity)::text)
            FROM sale_rule r WHERE $scopeFilter AND product_id=:id ORDER BY created_at,id
        """.trimIndent(), args)
        val combo = rows("""
            SELECT to_jsonb(c) || jsonb_build_object('groups', COALESCE(
                (SELECT jsonb_agg(to_jsonb(g) ORDER BY g.sort_order,g.id) FROM combo_group g WHERE g.combo_id=c.id),'[]'),
                'items', COALESCE(
                (SELECT jsonb_agg(to_jsonb(i) || jsonb_build_object('quantity',trim_scale(i.quantity)::text,
                    'component_name',p.name,'component_sku_name',s.name,
                    'available',p.state='active' AND (i.component_sku_id IS NULL OR s.active)
                        AND NOT EXISTS (SELECT FROM combo sub WHERE sub.product_id=p.id))
                    ORDER BY (i.replaces_item_id IS NOT NULL),i.created_at,i.id)
                FROM combo_item i JOIN product p ON p.id=i.component_product_id
                LEFT JOIN product_sku s ON s.id=i.component_sku_id WHERE i.combo_id=c.id),'[]'))
            FROM combo c WHERE $menuFilter AND product_id=:id
        """.trimIndent(), args).singleOrNull()
        val options = rows("""
            SELECT to_jsonb(g) || jsonb_build_object('items', COALESCE(
                (SELECT jsonb_agg(to_jsonb(i) || jsonb_build_object('used_in_saved_revision', EXISTS (
                    SELECT FROM menu_revision r WHERE r.merchant_id=g.merchant_id AND r.store_id=g.store_id AND r.menu_id=g.menu_id
                        AND r.state='saved' AND (r.snapshot->'option_items') @> jsonb_build_array(jsonb_build_object('id',i.id))
                )) ORDER BY i.name,i.id) FROM option_item i WHERE i.group_id=g.id),'[]'))
            FROM option_group g WHERE $menuFilter AND product_id=:id ORDER BY name,id
        """.trimIndent(), args)
        val measured = rules.firstOrNull { it["sku_id"].isNull && it["kind"].asText() == "measured" }
        val mode = if (measured != null) "measured" else rules.firstOrNull {
            it["sku_id"].isNull && it["kind"].asText() in listOf("fixed", "variant")
        }?.get("kind")?.asText() ?: "fixed"
        val live = skus.filter { it["active"].asBoolean() }
        val confirmed = when (mode) {
            "measured" -> measured != null && !measured["confirmed_at"].isNull && !measured["portion_quantity"].isNull &&
                !measured["portion_unit"].isNull && !measured["portion_sales_unit"].isNull && !measured["portion_price_minor"].isNull &&
                prices.any { it["id"].asText() == measured["source_price_id"].asText() && it["status"].asText() == "confirmed" }
            "variant" -> live.isNotEmpty() && live.all { sku ->
                prices.any { it["sku_id"].asText() == sku["id"].asText() && it["status"].asText() == "confirmed" &&
                    it["billing_unit"].asText() == sku["billing_unit"].asText() }
            }
            else -> prices.any { it["sku_id"].isNull && it["status"].asText() == "confirmed" }
        }
        val drafts = editorDrafts(scope)
        return mapOf(
            "product" to product, "categories" to productWithCategories["categories"],
            "mode" to mode, "skus" to skus, "reference_prices" to prices, "sale_rules" to rules,
            "default_sku" to (if (mode == "variant") live.firstOrNull() else skuRows.firstOrNull { it.path("implicit_default").asBoolean() }),
            "photos" to photos(scope, id),
            "combo" to combo, "option_groups" to options,
            "draft_skus" to drafts.path(id.toString()).takeUnless { it.isMissingNode },
            "sales_draft" to drafts.path("sales:$id").takeUnless { it.isMissingNode },
            "platform_links" to platformLinks(scope, id),
            "price_blockers" to CentralPriceRules.publicationIssues(product["state"].asText(), confirmed),
        )
    }

    fun photos(scope: MenuScope, product: UUID) = rows("""
        SELECT photo FROM (
            SELECT jsonb_build_object('id',id,'position',position,'content_type',content_type) AS photo,position
            FROM product_photo WHERE $menuFilter AND product_id=:product
            UNION ALL
            SELECT jsonb_build_object('id',p.id,'position',0,'legacy',true),0 FROM product p
            WHERE $menuFilter AND p.id=:product AND $legacyPhotoPredicate
              AND NOT EXISTS (SELECT FROM product_photo pp WHERE pp.product_id=p.id)
        ) entries ORDER BY position
    """.trimIndent(), scope.parameters + ("product" to product))

    fun legacyPhotoKey(scope: MenuScope, product: UUID): String? = rows("""
        SELECT to_jsonb(a.object_key) FROM product p JOIN source_asset a ON a.id=p.image_asset_id
        WHERE p.merchant_id=:merchant AND p.store_id=:store AND p.menu_id=:menu AND p.id=:product
          AND $legacyPhotoPredicate
    """.trimIndent(), scope.parameters + ("product" to product)).singleOrNull()?.asText()

    fun candidates(scope: MenuScope, id: UUID): List<JsonNode> {
        product(scope, id)
        return rows("""
            SELECT to_jsonb(c) FROM recognition_price_candidate c
            WHERE $scopeFilter AND product_id=:id ORDER BY created_at,id
        """.trimIndent(), scope.parameters + ("id" to id))
    }

    fun appendCandidate(scope: MenuScope, product: UUID?, candidate: RecognitionCandidateInput): UUID {
        CentralPriceRules.validate(candidate.amountMinor)
        if (candidate.confidence?.let { it < java.math.BigDecimal.ZERO || it > java.math.BigDecimal.ONE } == true) {
            invalid("候选置信度须在 0 到 1 之间。")
        }
        val productTask = product?.let { product(scope, it)["recognition_task_id"].takeUnless(JsonNode::isNull)?.asText() }
        val id = UUID.randomUUID()
        val inserted = db.update("""
            INSERT INTO recognition_price_candidate (id,merchant_id,store_id,product_id,name_region_id,
                price_region_id,raw_text,amount_minor,billing_unit,confidence)
            SELECT :id,:merchant,:store,:product,:nameRegion,price.id,:text,:amount,:unit,:confidence
            FROM recognition_region price JOIN recognition_page page ON page.id=price.page_id
            LEFT JOIN recognition_region name_region ON name_region.id=:nameRegion
                AND name_region.merchant_id=price.merchant_id AND name_region.store_id=price.store_id
            LEFT JOIN recognition_page name_page ON name_page.id=name_region.page_id
            WHERE price.id=:priceRegion AND price.merchant_id=:merchant AND price.store_id=:store
              AND (CAST(:nameRegion AS uuid) IS NULL OR name_page.task_id=page.task_id)
              AND (CAST(:task AS uuid) IS NULL OR page.task_id=CAST(:task AS uuid))
        """.trimIndent(), scope.parameters + mapOf("id" to id, "product" to product, "nameRegion" to candidate.nameRegionId,
            "priceRegion" to candidate.priceRegionId, "text" to candidate.rawText, "amount" to candidate.amountMinor,
            "unit" to candidate.billingUnit, "confidence" to candidate.confidence, "task" to productTask))
        if (inserted != 1) missing()
        return id
    }

    fun platformLinks(scope: MenuScope, id: UUID): List<JsonNode> = rows("""
        SELECT jsonb_build_object('external_product_id', external_product_id, 'observed_state', observed_state)
        FROM platform_product_config WHERE $menuFilter AND product_id=:id ORDER BY id
    """.trimIndent(), scope.parameters + ("id" to id))

    fun editorDrafts(scope: MenuScope) = rows("""
        SELECT COALESCE(m.current_editor_drafts, (
            SELECT r.snapshot->'editor_drafts' FROM menu_revision r WHERE r.menu_id=m.id
            ORDER BY r.revision_no DESC LIMIT 1
        ), '{}'::jsonb) FROM master_menu m WHERE $scopeFilter AND id=:menu
    """.trimIndent(), scope.parameters).singleOrNull()?.deepCopy<com.fasterxml.jackson.databind.node.ObjectNode>()
        ?: json.createObjectNode()

    fun updateEditor(scope: MenuScope, drafts: JsonNode) {
        db.update("""UPDATE master_menu SET current_editor_drafts=CAST(:drafts AS jsonb),
            version=version+1,updated_at=now() WHERE $scopeFilter AND id=:menu""",
            scope.parameters + ("drafts" to drafts.toString()))
    }

    fun revision(scope: MenuScope, saved: Boolean, editorDrafts: JsonNode = editorDrafts(scope)) {
        val revision = UUID.randomUUID()
        db.update("""
            INSERT INTO menu_revision (id,merchant_id,store_id,menu_id,revision_no,state,actor_id,snapshot)
            SELECT :revision,:merchant,:store,:menu,
                COALESCE((SELECT max(revision_no) FROM menu_revision WHERE $menuFilter),0)+1,
                :state,:actor,jsonb_build_object(
                    'categories', (SELECT COALESCE(jsonb_agg(to_jsonb(c) ORDER BY c.id),'[]') FROM menu_category c WHERE $menuFilter),
                    'products', COALESCE((SELECT jsonb_agg(to_jsonb(p) ORDER BY p.id) FROM selected_products p),'[]'),
                    'product_categories', COALESCE((SELECT jsonb_agg(to_jsonb(m) ORDER BY m.product_id,m.category_id)
                        FROM product_category_membership m JOIN selected_products p ON p.id=m.product_id),'[]'),
                    'skus', COALESCE((SELECT jsonb_agg(to_jsonb(s) ORDER BY s.id) FROM product_sku s
                        JOIN selected_products p ON p.id=s.product_id),'[]'),
                    'reference_prices', COALESCE((SELECT jsonb_agg(to_jsonb(r) ORDER BY r.id) FROM reference_price r
                        JOIN selected_products p ON p.id=r.product_id),'[]'),
                    'sale_rules', COALESCE((SELECT jsonb_agg(to_jsonb(r) ORDER BY r.id) FROM sale_rule r
                        JOIN selected_products p ON p.id=r.product_id),'[]'),
                    'combos', COALESCE((SELECT jsonb_agg(to_jsonb(c) ORDER BY c.id) FROM combo c
                        JOIN selected_products p ON p.id=c.product_id),'[]'),
                    'combo_items', COALESCE((SELECT jsonb_agg(to_jsonb(i) ORDER BY i.id) FROM combo_item i
                        JOIN selected_products p ON p.id=i.combo_product_id),'[]'),
                    'option_groups', COALESCE((SELECT jsonb_agg(to_jsonb(g) ORDER BY g.id) FROM selected_option_groups g),'[]'),
                    'option_items', COALESCE((SELECT jsonb_agg(to_jsonb(i) ORDER BY i.id) FROM option_item i
                        JOIN selected_option_groups g ON g.id=i.group_id),'[]'),
                    'editor_drafts', CAST(:drafts AS jsonb))
        """.trimIndent().let {
            """
                WITH selected_products AS (
                    SELECT * FROM product WHERE $menuFilter AND (NOT :saved OR state IN ('active','archived'))
                ), selected_option_groups AS (
                    SELECT g.* FROM option_group g JOIN selected_products p ON p.id=g.product_id
                ) $it
            """.trimIndent()
        }, scope.parameters + mapOf("revision" to revision, "state" to if (saved) "saved" else "draft",
            "saved" to saved, "drafts" to editorDrafts.toString()))
        db.update("""
            UPDATE master_menu SET version=version+1, updated_at=now(),
                current_editor_drafts=CASE WHEN current_editor_drafts IS NOT NULL THEN CAST(:drafts AS jsonb) END,
                state=CASE WHEN :saved THEN 'saved' ELSE state END,
                saved_revision_id=CASE WHEN :saved THEN :revision ELSE saved_revision_id END
            WHERE $scopeFilter AND id=:menu
        """.trimIndent(), scope.parameters + mapOf("saved" to saved, "revision" to revision, "drafts" to editorDrafts.toString()))
    }

    companion object {
        internal const val legacyPhotoPredicate = """
            p.image_asset_id IS NOT NULL
            AND NOT EXISTS (SELECT 1 FROM source_asset a WHERE a.id=p.image_asset_id AND a.retained_recognition_evidence)
            AND NOT EXISTS (SELECT 1 FROM recognition_page rp
                WHERE p.image_asset_id IN (rp.original_asset_id,rp.processed_asset_id))
            AND NOT EXISTS (SELECT 1 FROM import_page ip WHERE ip.source_asset_id=p.image_asset_id)
            AND NOT EXISTS (SELECT 1 FROM source_asset a JOIN recognition_page rp
                ON a.original_asset_id IN (rp.original_asset_id,rp.processed_asset_id)
                WHERE a.id=p.image_asset_id)
        """
        private const val productCategories = """
            COALESCE((SELECT jsonb_agg(jsonb_build_object('id',c.id,'name',c.name) ORDER BY c.sort_order,c.name,c.id)
                FROM product_category_membership m JOIN menu_category c ON c.id=m.category_id
                WHERE m.product_id=p.id AND c.archived_at IS NULL),'[]'::jsonb)
        """
        const val scopeFilter = "merchant_id=:merchant AND store_id=:store"
        const val menuFilter = "$scopeFilter AND menu_id=:menu"
    }
}
