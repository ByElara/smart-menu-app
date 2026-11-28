-- Storage contracts for existing mappings and history. No publisher or platform calls are installed.
CREATE TABLE platform_connection (
    id uuid PRIMARY KEY,
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    version bigint NOT NULL DEFAULT 1 CHECK (version > 0),
    merchant_id uuid NOT NULL REFERENCES merchant(id),
    platform text NOT NULL CHECK (platform = 'meituan'),
    state text NOT NULL DEFAULT 'pending' CHECK (state IN ('pending', 'active', 'expired', 'revoked')),
    secret_ref text,
    capabilities jsonb NOT NULL,
    expires_at timestamptz,
    CHECK (state <> 'active' OR secret_ref IS NOT NULL),
    UNIQUE (merchant_id, id)
);

CREATE TABLE platform_store_binding (
    id uuid PRIMARY KEY,
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    version bigint NOT NULL DEFAULT 1 CHECK (version > 0),
    merchant_id uuid NOT NULL REFERENCES merchant(id),
    store_id uuid NOT NULL,
    FOREIGN KEY (merchant_id, store_id) REFERENCES store(merchant_id, id),
    UNIQUE (merchant_id, store_id, id),
    connection_id uuid NOT NULL,
    external_store_id text NOT NULL,
    active boolean NOT NULL DEFAULT true,
    FOREIGN KEY (merchant_id, connection_id) REFERENCES platform_connection(merchant_id, id),
    UNIQUE (connection_id, external_store_id)
);

CREATE TABLE platform_menu_config (
    id uuid PRIMARY KEY,
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    version bigint NOT NULL DEFAULT 1 CHECK (version > 0),
    merchant_id uuid NOT NULL REFERENCES merchant(id),
    store_id uuid NOT NULL,
    FOREIGN KEY (merchant_id, store_id) REFERENCES store(merchant_id, id),
    UNIQUE (merchant_id, store_id, id),
    binding_id uuid NOT NULL,
    master_menu_id uuid NOT NULL,
    revision_no integer NOT NULL DEFAULT 1 CHECK (revision_no > 0),
    FOREIGN KEY (merchant_id, store_id, binding_id) REFERENCES platform_store_binding(merchant_id, store_id, id),
    FOREIGN KEY (merchant_id, store_id, master_menu_id) REFERENCES master_menu(merchant_id, store_id, id),
    UNIQUE (binding_id, master_menu_id),
    UNIQUE (merchant_id, store_id, id, master_menu_id),
    UNIQUE (merchant_id, store_id, id, master_menu_id, binding_id)
);

CREATE TABLE platform_category_mapping (
    id uuid PRIMARY KEY,
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    version bigint NOT NULL DEFAULT 1 CHECK (version > 0),
    merchant_id uuid NOT NULL REFERENCES merchant(id),
    store_id uuid NOT NULL,
    FOREIGN KEY (merchant_id, store_id) REFERENCES store(merchant_id, id),
    UNIQUE (merchant_id, store_id, id),
    config_id uuid NOT NULL,
    menu_id uuid NOT NULL,
    category_id uuid NOT NULL,
    external_category_id text NOT NULL,
    FOREIGN KEY (merchant_id, store_id, config_id, menu_id) REFERENCES platform_menu_config(merchant_id, store_id, id, master_menu_id),
    FOREIGN KEY (merchant_id, store_id, menu_id, category_id) REFERENCES menu_category(merchant_id, store_id, menu_id, id),
    UNIQUE (config_id, category_id),
    UNIQUE (merchant_id, store_id, config_id, id)
);

CREATE TABLE platform_product_config (
    id uuid PRIMARY KEY,
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    version bigint NOT NULL DEFAULT 1 CHECK (version > 0),
    merchant_id uuid NOT NULL REFERENCES merchant(id),
    store_id uuid NOT NULL,
    FOREIGN KEY (merchant_id, store_id) REFERENCES store(merchant_id, id),
    UNIQUE (merchant_id, store_id, id),
    config_id uuid NOT NULL,
    menu_id uuid NOT NULL,
    binding_id uuid NOT NULL,
    product_id uuid NOT NULL,
    category_mapping_id uuid,
    external_category_override text,
    name_override text,
    image_override_asset_id uuid,
    description_override text,
    desired_state text CHECK (desired_state IN ('on_sale', 'off_sale')),
    observed_state text NOT NULL DEFAULT 'unknown' CHECK (observed_state IN ('on_sale', 'off_sale', 'unknown')),
    external_product_id text,
    base_menu_revision_id uuid,
    confirmed_effective_fields jsonb,
    FOREIGN KEY (merchant_id, store_id, config_id, menu_id, binding_id) REFERENCES platform_menu_config(merchant_id, store_id, id, master_menu_id, binding_id),
    FOREIGN KEY (merchant_id, store_id, menu_id, product_id) REFERENCES product(merchant_id, store_id, menu_id, id),
    FOREIGN KEY (merchant_id, store_id, config_id, category_mapping_id) REFERENCES platform_category_mapping(merchant_id, store_id, config_id, id),
    FOREIGN KEY (merchant_id, store_id, image_override_asset_id) REFERENCES source_asset(merchant_id, store_id, id),
    FOREIGN KEY (merchant_id, store_id, menu_id, base_menu_revision_id) REFERENCES menu_revision(merchant_id, store_id, menu_id, id),
    UNIQUE (config_id, product_id),
    UNIQUE (binding_id, external_product_id),
    UNIQUE (merchant_id, store_id, id, product_id),
    UNIQUE (merchant_id, store_id, config_id, id)
);

CREATE TABLE platform_sku_config (
    id uuid PRIMARY KEY,
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    version bigint NOT NULL DEFAULT 1 CHECK (version > 0),
    merchant_id uuid NOT NULL REFERENCES merchant(id),
    store_id uuid NOT NULL,
    FOREIGN KEY (merchant_id, store_id) REFERENCES store(merchant_id, id),
    UNIQUE (merchant_id, store_id, id),
    platform_product_id uuid NOT NULL,
    product_id uuid NOT NULL,
    sku_id uuid,
    external_sku_id text,
    name_override text,
    sale_price_minor bigint CHECK (sale_price_minor BETWEEN 0 AND 9007199254740991),
    currency text NOT NULL DEFAULT 'CNY' CHECK (currency = 'CNY'),
    FOREIGN KEY (merchant_id, store_id, platform_product_id, product_id) REFERENCES platform_product_config(merchant_id, store_id, id, product_id),
    FOREIGN KEY (merchant_id, store_id, product_id, sku_id) REFERENCES product_sku(merchant_id, store_id, product_id, id),
    UNIQUE NULLS NOT DISTINCT (platform_product_id, sku_id),
    UNIQUE (platform_product_id, external_sku_id)
);

CREATE TABLE publish_batch (
    id uuid PRIMARY KEY,
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    version bigint NOT NULL DEFAULT 1 CHECK (version > 0),
    merchant_id uuid NOT NULL REFERENCES merchant(id),
    store_id uuid NOT NULL,
    FOREIGN KEY (merchant_id, store_id) REFERENCES store(merchant_id, id),
    UNIQUE (merchant_id, store_id, id),
    config_id uuid NOT NULL,
    menu_id uuid NOT NULL,
    menu_revision_id uuid NOT NULL,
    config_revision_no integer NOT NULL CHECK (config_revision_no > 0),
    confirmed_by uuid NOT NULL,
    confirmed_at timestamptz NOT NULL,
    idempotency_key text NOT NULL,
    snapshot_hash text NOT NULL,
    status text NOT NULL DEFAULT 'queued' CHECK (status IN ('queued', 'running', 'succeeded', 'partial', 'failed', 'pending_verification')),
    FOREIGN KEY (merchant_id, store_id, config_id, menu_id) REFERENCES platform_menu_config(merchant_id, store_id, id, master_menu_id),
    FOREIGN KEY (merchant_id, store_id, menu_id, menu_revision_id) REFERENCES menu_revision(merchant_id, store_id, menu_id, id),
    FOREIGN KEY (merchant_id, confirmed_by) REFERENCES tenant_user(merchant_id, id),
    UNIQUE (config_id, idempotency_key),
    UNIQUE (merchant_id, store_id, config_id, id)
);

CREATE TABLE publish_item (
    id uuid PRIMARY KEY,
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    version bigint NOT NULL DEFAULT 1 CHECK (version > 0),
    merchant_id uuid NOT NULL REFERENCES merchant(id),
    store_id uuid NOT NULL,
    FOREIGN KEY (merchant_id, store_id) REFERENCES store(merchant_id, id),
    UNIQUE (merchant_id, store_id, id),
    batch_id uuid NOT NULL,
    config_id uuid NOT NULL,
    platform_product_id uuid NOT NULL,
    operation text NOT NULL CHECK (operation IN ('create', 'update', 'off_sale')),
    external_product_id text,
    snapshot jsonb NOT NULL,
    status text NOT NULL DEFAULT 'queued' CHECK (status IN ('queued', 'executing', 'succeeded', 'failed', 'pending_verification')),
    CHECK (operation = 'create' OR external_product_id IS NOT NULL),
    FOREIGN KEY (merchant_id, store_id, config_id, batch_id) REFERENCES publish_batch(merchant_id, store_id, config_id, id),
    FOREIGN KEY (merchant_id, store_id, config_id, platform_product_id) REFERENCES platform_product_config(merchant_id, store_id, config_id, id),
    UNIQUE (batch_id, platform_product_id)
);

CREATE TABLE publish_attempt (
    id uuid PRIMARY KEY,
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    version bigint NOT NULL DEFAULT 1 CHECK (version > 0),
    merchant_id uuid NOT NULL REFERENCES merchant(id),
    store_id uuid NOT NULL,
    FOREIGN KEY (merchant_id, store_id) REFERENCES store(merchant_id, id),
    UNIQUE (merchant_id, store_id, id),
    item_id uuid NOT NULL,
    ordinal integer NOT NULL CHECK (ordinal > 0),
    kind text NOT NULL CHECK (kind IN ('submit', 'verify')),
    request_key text NOT NULL,
    lease_until timestamptz,
    status text NOT NULL DEFAULT 'running' CHECK (status IN ('running', 'finished', 'timed_out')),
    FOREIGN KEY (merchant_id, store_id, item_id) REFERENCES publish_item(merchant_id, store_id, id),
    UNIQUE (item_id, ordinal)
);

CREATE TABLE publish_result (
    id uuid PRIMARY KEY,
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    version bigint NOT NULL DEFAULT 1 CHECK (version > 0),
    merchant_id uuid NOT NULL REFERENCES merchant(id),
    store_id uuid NOT NULL,
    FOREIGN KEY (merchant_id, store_id) REFERENCES store(merchant_id, id),
    UNIQUE (merchant_id, store_id, id),
    attempt_id uuid NOT NULL UNIQUE,
    outcome text NOT NULL CHECK (outcome IN ('succeeded', 'rejected', 'unknown', 'not_found')),
    external_product_id text,
    platform_request_id text,
    error_code text,
    detail text,
    FOREIGN KEY (merchant_id, store_id, attempt_id) REFERENCES publish_attempt(merchant_id, store_id, id)
);

CREATE INDEX platform_product_central ON platform_product_config(merchant_id, store_id, product_id);
CREATE INDEX platform_sku_central ON platform_sku_config(merchant_id, store_id, product_id, sku_id);
CREATE INDEX publish_item_platform ON publish_item(merchant_id, store_id, platform_product_id);
