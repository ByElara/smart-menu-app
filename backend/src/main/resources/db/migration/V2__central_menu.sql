CREATE TABLE merchant (
    id uuid PRIMARY KEY,
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    version bigint NOT NULL DEFAULT 1 CHECK (version > 0),
    name text NOT NULL CHECK (btrim(name) <> '')
);

CREATE TABLE tenant_user (
    id uuid PRIMARY KEY,
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    version bigint NOT NULL DEFAULT 1 CHECK (version > 0),
    merchant_id uuid NOT NULL REFERENCES merchant(id),
    identity_id uuid NOT NULL,
    role text NOT NULL CHECK (role IN ('owner', 'editor', 'reader')),
    active boolean NOT NULL DEFAULT true,
    UNIQUE (merchant_id, id),
    UNIQUE (merchant_id, identity_id)
);

CREATE TABLE store (
    id uuid PRIMARY KEY,
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    version bigint NOT NULL DEFAULT 1 CHECK (version > 0),
    merchant_id uuid NOT NULL REFERENCES merchant(id),
    name text NOT NULL CHECK (btrim(name) <> ''),
    address text,
    UNIQUE (merchant_id, id)
);

CREATE TABLE master_menu (
    id uuid PRIMARY KEY,
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    version bigint NOT NULL DEFAULT 1 CHECK (version > 0),
    merchant_id uuid NOT NULL REFERENCES merchant(id),
    store_id uuid NOT NULL,
    FOREIGN KEY (merchant_id, store_id) REFERENCES store(merchant_id, id),
    UNIQUE (merchant_id, store_id, id),
    name text NOT NULL,
    state text NOT NULL DEFAULT 'draft' CHECK (state IN ('draft', 'saved')),
    saved_revision_id uuid,
    CHECK ((state = 'saved') = (saved_revision_id IS NOT NULL))
);

CREATE TABLE menu_revision (
    id uuid PRIMARY KEY,
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    version bigint NOT NULL DEFAULT 1 CHECK (version > 0),
    merchant_id uuid NOT NULL REFERENCES merchant(id),
    store_id uuid NOT NULL,
    FOREIGN KEY (merchant_id, store_id) REFERENCES store(merchant_id, id),
    UNIQUE (merchant_id, store_id, id),
    menu_id uuid NOT NULL,
    revision_no integer NOT NULL CHECK (revision_no > 0),
    state text NOT NULL CHECK (state IN ('draft', 'saved')),
    snapshot jsonb NOT NULL,
    actor_id uuid NOT NULL,
    FOREIGN KEY (merchant_id, store_id, menu_id) REFERENCES master_menu(merchant_id, store_id, id),
    FOREIGN KEY (merchant_id, actor_id) REFERENCES tenant_user(merchant_id, id),
    UNIQUE (merchant_id, store_id, menu_id, id),
    UNIQUE (menu_id, revision_no)
);

ALTER TABLE master_menu ADD FOREIGN KEY (merchant_id, store_id, id, saved_revision_id)
    REFERENCES menu_revision(merchant_id, store_id, menu_id, id);

CREATE TABLE menu_category (
    id uuid PRIMARY KEY,
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    version bigint NOT NULL DEFAULT 1 CHECK (version > 0),
    merchant_id uuid NOT NULL REFERENCES merchant(id),
    store_id uuid NOT NULL,
    FOREIGN KEY (merchant_id, store_id) REFERENCES store(merchant_id, id),
    UNIQUE (merchant_id, store_id, id),
    menu_id uuid NOT NULL,
    name text NOT NULL CHECK (btrim(name) <> ''),
    sort_order integer NOT NULL DEFAULT 0 CHECK (sort_order >= 0),
    archived_at timestamptz,
    FOREIGN KEY (merchant_id, store_id, menu_id) REFERENCES master_menu(merchant_id, store_id, id),
    UNIQUE (merchant_id, store_id, menu_id, id)
);

CREATE TABLE product (
    id uuid PRIMARY KEY,
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    version bigint NOT NULL DEFAULT 1 CHECK (version > 0),
    merchant_id uuid NOT NULL REFERENCES merchant(id),
    store_id uuid NOT NULL,
    FOREIGN KEY (merchant_id, store_id) REFERENCES store(merchant_id, id),
    UNIQUE (merchant_id, store_id, id),
    menu_id uuid NOT NULL,
    category_id uuid,
    name text NOT NULL CHECK (btrim(name) <> ''),
    description text,
    image_asset_id uuid,
    state text NOT NULL DEFAULT 'draft' CHECK (state IN ('draft', 'incomplete', 'active', 'archived')),
    recognition_task_id uuid,
    source_region_id uuid,
    archived_at timestamptz,
    FOREIGN KEY (merchant_id, store_id, menu_id) REFERENCES master_menu(merchant_id, store_id, id),
    FOREIGN KEY (merchant_id, store_id, menu_id, category_id) REFERENCES menu_category(merchant_id, store_id, menu_id, id),
    CHECK ((state = 'archived') = (archived_at IS NOT NULL)),
    UNIQUE (merchant_id, store_id, menu_id, id)
);

CREATE TABLE product_sku (
    id uuid PRIMARY KEY,
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    version bigint NOT NULL DEFAULT 1 CHECK (version > 0),
    merchant_id uuid NOT NULL REFERENCES merchant(id),
    store_id uuid NOT NULL,
    FOREIGN KEY (merchant_id, store_id) REFERENCES store(merchant_id, id),
    UNIQUE (merchant_id, store_id, id),
    product_id uuid NOT NULL,
    name text NOT NULL CHECK (btrim(name) <> ''),
    billing_unit text NOT NULL CHECK (btrim(billing_unit) <> ''),
    confirmed_by uuid NOT NULL,
    confirmed_at timestamptz NOT NULL,
    active boolean NOT NULL DEFAULT true,
    FOREIGN KEY (merchant_id, store_id, product_id) REFERENCES product(merchant_id, store_id, id),
    FOREIGN KEY (merchant_id, confirmed_by) REFERENCES tenant_user(merchant_id, id),
    UNIQUE (merchant_id, store_id, product_id, id)
);

CREATE TABLE reference_price (
    id uuid PRIMARY KEY,
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    version bigint NOT NULL DEFAULT 1 CHECK (version > 0),
    merchant_id uuid NOT NULL REFERENCES merchant(id),
    store_id uuid NOT NULL,
    FOREIGN KEY (merchant_id, store_id) REFERENCES store(merchant_id, id),
    UNIQUE (merchant_id, store_id, id),
    product_id uuid NOT NULL,
    sku_id uuid,
    amount_minor bigint CHECK (amount_minor BETWEEN 0 AND 9007199254740991),
    currency text NOT NULL DEFAULT 'CNY' CHECK (currency = 'CNY'),
    billing_unit text CHECK (btrim(billing_unit) <> ''),
    status text NOT NULL DEFAULT 'missing' CHECK (status IN ('missing', 'pending', 'confirmed')),
    candidate_id uuid,
    confirmed_by uuid,
    confirmed_at timestamptz,
    FOREIGN KEY (merchant_id, store_id, product_id) REFERENCES product(merchant_id, store_id, id),
    FOREIGN KEY (merchant_id, store_id, product_id, sku_id) REFERENCES product_sku(merchant_id, store_id, product_id, id),
    FOREIGN KEY (merchant_id, confirmed_by) REFERENCES tenant_user(merchant_id, id),
    CHECK (status <> 'missing' OR amount_minor IS NULL),
    CHECK (status <> 'confirmed' OR (amount_minor IS NOT NULL AND billing_unit IS NOT NULL)),
    CHECK ((status = 'confirmed' AND confirmed_by IS NOT NULL AND confirmed_at IS NOT NULL)
           OR (status <> 'confirmed' AND confirmed_by IS NULL AND confirmed_at IS NULL)),
    UNIQUE (merchant_id, store_id, product_id, id),
    UNIQUE NULLS NOT DISTINCT (product_id, sku_id, billing_unit)
);

CREATE TABLE sale_rule (
    id uuid PRIMARY KEY,
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    version bigint NOT NULL DEFAULT 1 CHECK (version > 0),
    merchant_id uuid NOT NULL REFERENCES merchant(id),
    store_id uuid NOT NULL,
    FOREIGN KEY (merchant_id, store_id) REFERENCES store(merchant_id, id),
    UNIQUE (merchant_id, store_id, id),
    product_id uuid NOT NULL,
    sku_id uuid,
    kind text NOT NULL CHECK (kind IN ('fixed', 'variant', 'measured', 'combo', 'options')),
    source_price_id uuid,
    portion_quantity numeric(18,6) CHECK (portion_quantity > 0),
    portion_unit text,
    portion_price_minor bigint CHECK (portion_price_minor BETWEEN 0 AND 9007199254740991),
    portion_currency text NOT NULL DEFAULT 'CNY' CHECK (portion_currency = 'CNY'),
    confirmed_by uuid,
    confirmed_at timestamptz,
    FOREIGN KEY (merchant_id, store_id, product_id) REFERENCES product(merchant_id, store_id, id),
    FOREIGN KEY (merchant_id, store_id, product_id, sku_id) REFERENCES product_sku(merchant_id, store_id, product_id, id),
    FOREIGN KEY (merchant_id, store_id, product_id, source_price_id) REFERENCES reference_price(merchant_id, store_id, product_id, id),
    FOREIGN KEY (merchant_id, confirmed_by) REFERENCES tenant_user(merchant_id, id),
    UNIQUE NULLS NOT DISTINCT (product_id, sku_id, kind)
);

CREATE UNIQUE INDEX menu_category_live_name ON menu_category(menu_id, lower(name)) WHERE archived_at IS NULL;
CREATE INDEX menu_category_order ON menu_category(merchant_id, store_id, menu_id, sort_order, id) WHERE archived_at IS NULL;
CREATE INDEX product_list ON product(merchant_id, store_id, menu_id, state, name, id);
CREATE INDEX product_category ON product(merchant_id, store_id, menu_id, category_id);
CREATE UNIQUE INDEX product_sku_live_name ON product_sku(product_id, lower(name)) WHERE active;
CREATE UNIQUE INDEX sale_rule_primary_price_mode ON sale_rule(product_id)
    WHERE sku_id IS NULL AND kind IN ('fixed', 'variant');
