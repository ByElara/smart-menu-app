-- Represent a fixed product by a stable SKU while keeping its legacy product-level price.
ALTER TABLE product_sku ADD COLUMN implicit_default boolean NOT NULL DEFAULT false;
ALTER TABLE product_sku ALTER COLUMN billing_unit DROP NOT NULL;
ALTER TABLE product_sku ALTER COLUMN confirmed_by DROP NOT NULL;
ALTER TABLE product_sku ALTER COLUMN confirmed_at DROP NOT NULL;
ALTER TABLE product_sku ADD CONSTRAINT product_sku_confirmation CHECK (
    implicit_default OR (confirmed_by IS NOT NULL AND confirmed_at IS NOT NULL)
);
CREATE UNIQUE INDEX product_single_implicit_sku ON product_sku(product_id) WHERE implicit_default;
DROP INDEX product_sku_live_name;
CREATE UNIQUE INDEX product_sku_live_name ON product_sku(product_id, lower(name)) WHERE active AND NOT implicit_default;

INSERT INTO product_sku (id,merchant_id,store_id,product_id,name,billing_unit,implicit_default)
SELECT p.id,p.merchant_id,p.store_id,p.id,'默认规格',
    CASE WHEN measured.id IS NULL THEN rp.billing_unit
         WHEN measured.confirmed_at IS NOT NULL AND measured.portion_price_minor IS NOT NULL THEN measured.portion_sales_unit END,true
FROM product p
LEFT JOIN sale_rule measured ON measured.product_id=p.id AND measured.sku_id IS NULL AND measured.kind='measured'
LEFT JOIN LATERAL (
    SELECT billing_unit FROM reference_price r WHERE r.product_id=p.id AND r.sku_id IS NULL
    ORDER BY (r.status='confirmed') DESC,r.updated_at DESC,r.id LIMIT 1
) rp ON true
WHERE NOT EXISTS (SELECT 1 FROM sale_rule r WHERE r.product_id=p.id AND r.sku_id IS NULL AND r.kind = 'variant');

CREATE TABLE product_photo (
    id uuid PRIMARY KEY,
    merchant_id uuid NOT NULL,
    store_id uuid NOT NULL,
    menu_id uuid NOT NULL,
    product_id uuid NOT NULL,
    position integer NOT NULL CHECK (position >= 0),
    content_type text NOT NULL CHECK (content_type IN ('image/jpeg','image/png')),
    sha256 text NOT NULL CHECK (sha256 ~ '^[0-9a-f]{64}$'),
    content bytea NOT NULL CHECK (octet_length(content) BETWEEN 1 AND 4194304),
    FOREIGN KEY (merchant_id,store_id,menu_id,product_id) REFERENCES product(merchant_id,store_id,menu_id,id),
    UNIQUE (product_id,position) DEFERRABLE INITIALLY DEFERRED,
    UNIQUE (product_id,sha256)
);

CREATE TABLE combo_group (
    id uuid PRIMARY KEY,
    merchant_id uuid NOT NULL,
    store_id uuid NOT NULL,
    menu_id uuid NOT NULL,
    combo_id uuid NOT NULL,
    combo_product_id uuid NOT NULL,
    name text NOT NULL CHECK (btrim(name) <> ''),
    kind text NOT NULL CHECK (kind IN ('fixed','optional')),
    min_select integer NOT NULL CHECK (min_select >= 0),
    max_select integer NOT NULL CHECK (max_select >= min_select),
    sort_order integer NOT NULL CHECK (sort_order >= 0),
    FOREIGN KEY (merchant_id,store_id,menu_id,combo_id,combo_product_id)
        REFERENCES combo(merchant_id,store_id,menu_id,id,product_id),
    UNIQUE (combo_id,id)
);
ALTER TABLE combo_item ADD COLUMN group_id uuid,
    ADD COLUMN default_selected boolean NOT NULL DEFAULT false,
    ADD FOREIGN KEY (combo_id,group_id) REFERENCES combo_group(combo_id,id);
ALTER TABLE option_item ADD COLUMN default_selected boolean NOT NULL DEFAULT false;

ALTER TABLE master_menu ADD COLUMN current_editor_drafts jsonb
    CHECK (current_editor_drafts IS NULL OR jsonb_typeof(current_editor_drafts) = 'object');
