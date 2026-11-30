ALTER TABLE recognition_review_item
    ALTER COLUMN source_region_id DROP NOT NULL,
    ADD COLUMN relation_hints jsonb NOT NULL DEFAULT '[]'::jsonb
        CHECK (jsonb_typeof(relation_hints) = 'array');

CREATE TABLE combo (
    id uuid PRIMARY KEY,
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    version bigint NOT NULL DEFAULT 1 CHECK (version > 0),
    merchant_id uuid NOT NULL,
    store_id uuid NOT NULL,
    menu_id uuid NOT NULL,
    product_id uuid NOT NULL UNIQUE,
    name text NOT NULL CHECK (btrim(name) <> ''),
    FOREIGN KEY (merchant_id,store_id,menu_id,product_id) REFERENCES product(merchant_id,store_id,menu_id,id),
    UNIQUE (merchant_id,store_id,menu_id,id,product_id)
);

CREATE TABLE combo_item (
    id uuid PRIMARY KEY,
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    version bigint NOT NULL DEFAULT 1 CHECK (version > 0),
    merchant_id uuid NOT NULL,
    store_id uuid NOT NULL,
    menu_id uuid NOT NULL,
    combo_id uuid NOT NULL,
    combo_product_id uuid NOT NULL,
    component_product_id uuid NOT NULL,
    component_sku_id uuid,
    quantity numeric(18,6) NOT NULL CHECK (quantity > 0),
    extra_minor bigint NOT NULL DEFAULT 0 CHECK (extra_minor BETWEEN 0 AND 9007199254740991),
    currency text NOT NULL DEFAULT 'CNY' CHECK (currency = 'CNY'),
    replaces_item_id uuid,
    FOREIGN KEY (merchant_id,store_id,menu_id,combo_id,combo_product_id)
        REFERENCES combo(merchant_id,store_id,menu_id,id,product_id),
    FOREIGN KEY (merchant_id,store_id,menu_id,component_product_id) REFERENCES product(merchant_id,store_id,menu_id,id),
    FOREIGN KEY (merchant_id,store_id,component_product_id,component_sku_id)
        REFERENCES product_sku(merchant_id,store_id,product_id,id),
    UNIQUE (combo_id,id),
    FOREIGN KEY (combo_id,replaces_item_id) REFERENCES combo_item(combo_id,id),
    CHECK (combo_product_id <> component_product_id),
    CHECK (replaces_item_id IS NULL OR replaces_item_id <> id)
);

CREATE TABLE option_group (
    id uuid PRIMARY KEY,
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    version bigint NOT NULL DEFAULT 1 CHECK (version > 0),
    merchant_id uuid NOT NULL,
    store_id uuid NOT NULL,
    menu_id uuid NOT NULL,
    product_id uuid NOT NULL,
    name text NOT NULL CHECK (btrim(name) <> ''),
    required boolean NOT NULL DEFAULT false,
    min_select integer NOT NULL DEFAULT 0,
    max_select integer NOT NULL,
    FOREIGN KEY (merchant_id,store_id,menu_id,product_id) REFERENCES product(merchant_id,store_id,menu_id,id),
    UNIQUE (merchant_id,store_id,id),
    UNIQUE (product_id,name),
    CHECK (min_select >= 0 AND max_select >= min_select AND (NOT required OR min_select >= 1))
);

CREATE TABLE option_item (
    id uuid PRIMARY KEY,
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    version bigint NOT NULL DEFAULT 1 CHECK (version > 0),
    merchant_id uuid NOT NULL,
    store_id uuid NOT NULL,
    group_id uuid NOT NULL,
    name text NOT NULL CHECK (btrim(name) <> ''),
    extra_minor bigint NOT NULL DEFAULT 0 CHECK (extra_minor BETWEEN 0 AND 9007199254740991),
    currency text NOT NULL DEFAULT 'CNY' CHECK (currency = 'CNY'),
    active boolean NOT NULL DEFAULT true,
    FOREIGN KEY (merchant_id,store_id,group_id) REFERENCES option_group(merchant_id,store_id,id),
    UNIQUE (group_id,name)
);
