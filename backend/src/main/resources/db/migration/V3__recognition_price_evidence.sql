CREATE TABLE source_asset (
    id uuid PRIMARY KEY,
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    version bigint NOT NULL DEFAULT 1 CHECK (version > 0),
    merchant_id uuid NOT NULL REFERENCES merchant(id),
    store_id uuid NOT NULL,
    FOREIGN KEY (merchant_id, store_id) REFERENCES store(merchant_id, id),
    UNIQUE (merchant_id, store_id, id),
    object_key text NOT NULL UNIQUE,
    kind text NOT NULL CHECK (kind IN ('original', 'processed')),
    original_asset_id uuid,
    sha256 text NOT NULL,
    width integer NOT NULL CHECK (width > 0),
    height integer NOT NULL CHECK (height > 0),
    transform jsonb,
    FOREIGN KEY (merchant_id, store_id, original_asset_id) REFERENCES source_asset(merchant_id, store_id, id),
    CHECK ((kind = 'processed') = (original_asset_id IS NOT NULL))
);

CREATE TABLE recognition_task (
    id uuid PRIMARY KEY,
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    version bigint NOT NULL DEFAULT 1 CHECK (version > 0),
    merchant_id uuid NOT NULL REFERENCES merchant(id),
    store_id uuid NOT NULL,
    FOREIGN KEY (merchant_id, store_id) REFERENCES store(merchant_id, id),
    UNIQUE (merchant_id, store_id, id),
    requested_by uuid NOT NULL,
    status text NOT NULL DEFAULT 'queued' CHECK (status IN ('queued', 'processing', 'partial', 'succeeded', 'failed')),
    engine_version text,
    error_code text,
    FOREIGN KEY (merchant_id, requested_by) REFERENCES tenant_user(merchant_id, id)
);

CREATE TABLE recognition_page (
    id uuid PRIMARY KEY,
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    version bigint NOT NULL DEFAULT 1 CHECK (version > 0),
    merchant_id uuid NOT NULL REFERENCES merchant(id),
    store_id uuid NOT NULL,
    FOREIGN KEY (merchant_id, store_id) REFERENCES store(merchant_id, id),
    UNIQUE (merchant_id, store_id, id),
    task_id uuid NOT NULL,
    page_no integer NOT NULL CHECK (page_no > 0),
    original_asset_id uuid NOT NULL,
    processed_asset_id uuid,
    status text NOT NULL DEFAULT 'queued' CHECK (status IN ('queued', 'processing', 'succeeded', 'failed')),
    stage text NOT NULL DEFAULT 'upload' CHECK (stage IN ('upload', 'ocr', 'layout', 'pairing', 'done')),
    error_code text,
    FOREIGN KEY (merchant_id, store_id, task_id) REFERENCES recognition_task(merchant_id, store_id, id),
    FOREIGN KEY (merchant_id, store_id, original_asset_id) REFERENCES source_asset(merchant_id, store_id, id),
    FOREIGN KEY (merchant_id, store_id, processed_asset_id) REFERENCES source_asset(merchant_id, store_id, id),
    UNIQUE (task_id, page_no)
);

CREATE TABLE recognition_region (
    id uuid PRIMARY KEY,
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    version bigint NOT NULL DEFAULT 1 CHECK (version > 0),
    merchant_id uuid NOT NULL REFERENCES merchant(id),
    store_id uuid NOT NULL,
    FOREIGN KEY (merchant_id, store_id) REFERENCES store(merchant_id, id),
    UNIQUE (merchant_id, store_id, id),
    page_id uuid NOT NULL,
    raw_text text NOT NULL,
    polygon jsonb NOT NULL CHECK (jsonb_typeof(polygon) = 'array'),
    confidence numeric(5,4) CHECK (confidence BETWEEN 0 AND 1),
    reading_order integer,
    region_type text NOT NULL DEFAULT 'other' CHECK (region_type IN ('name', 'price', 'unit', 'spec', 'note', 'other')),
    FOREIGN KEY (merchant_id, store_id, page_id) REFERENCES recognition_page(merchant_id, store_id, id)
);

CREATE TABLE recognition_price_candidate (
    id uuid PRIMARY KEY,
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    version bigint NOT NULL DEFAULT 1 CHECK (version > 0),
    merchant_id uuid NOT NULL REFERENCES merchant(id),
    store_id uuid NOT NULL,
    FOREIGN KEY (merchant_id, store_id) REFERENCES store(merchant_id, id),
    UNIQUE (merchant_id, store_id, id),
    product_id uuid,
    name_region_id uuid,
    price_region_id uuid NOT NULL,
    raw_text text NOT NULL,
    amount_minor bigint CHECK (amount_minor BETWEEN 0 AND 9007199254740991),
    currency text NOT NULL DEFAULT 'CNY' CHECK (currency = 'CNY'),
    billing_unit text,
    confidence numeric(5,4) CHECK (confidence BETWEEN 0 AND 1),
    FOREIGN KEY (merchant_id, store_id, product_id) REFERENCES product(merchant_id, store_id, id),
    FOREIGN KEY (merchant_id, store_id, name_region_id) REFERENCES recognition_region(merchant_id, store_id, id),
    FOREIGN KEY (merchant_id, store_id, price_region_id) REFERENCES recognition_region(merchant_id, store_id, id)
);

ALTER TABLE product
    ADD FOREIGN KEY (merchant_id, store_id, image_asset_id) REFERENCES source_asset(merchant_id, store_id, id),
    ADD FOREIGN KEY (merchant_id, store_id, recognition_task_id) REFERENCES recognition_task(merchant_id, store_id, id),
    ADD FOREIGN KEY (merchant_id, store_id, source_region_id) REFERENCES recognition_region(merchant_id, store_id, id);

ALTER TABLE reference_price ADD FOREIGN KEY (merchant_id, store_id, candidate_id)
    REFERENCES recognition_price_candidate(merchant_id, store_id, id);

CREATE INDEX recognition_price_candidate_product ON recognition_price_candidate(merchant_id, store_id, product_id);
CREATE INDEX recognition_region_page ON recognition_region(merchant_id, store_id, page_id);
