ALTER TABLE recognition_task DROP CONSTRAINT recognition_task_status_check;
ALTER TABLE recognition_task
    ADD CHECK (status IN ('waiting_provider','queued','processing','partial','succeeded','failed','canceled')),
    ADD COLUMN import_session_id uuid,
    ADD COLUMN target_menu_id uuid,
    ADD COLUMN provider_name text,
    ADD COLUMN provider_kind text CHECK (provider_kind IN ('actual','fixture')),
    ADD COLUMN started_at timestamptz,
    ADD COLUMN finished_at timestamptz,
    ADD FOREIGN KEY (merchant_id, store_id, import_session_id) REFERENCES import_session(merchant_id, store_id, id),
    ADD FOREIGN KEY (merchant_id, store_id, target_menu_id) REFERENCES master_menu(merchant_id, store_id, id),
    ADD UNIQUE (import_session_id),
    ADD CHECK (import_session_id IS NULL OR target_menu_id IS NOT NULL);

ALTER TABLE recognition_page
    ADD COLUMN import_resource_id uuid,
    ADD COLUMN original_sha256 text CHECK (original_sha256 ~ '^[a-f0-9]{64}$'),
    ADD COLUMN lease_id uuid,
    ADD COLUMN lease_until timestamptz,
    ADD COLUMN retryable boolean,
    ADD UNIQUE (merchant_id,store_id,task_id,id),
    ADD UNIQUE (task_id,import_resource_id);

CREATE INDEX recognition_dispatch ON recognition_page(status,lease_until,task_id,page_no)
    WHERE import_resource_id IS NOT NULL AND status IN ('queued','processing');

CREATE TABLE recognition_ocr_attempt (
    id uuid PRIMARY KEY,
    merchant_id uuid NOT NULL,
    store_id uuid NOT NULL,
    task_id uuid NOT NULL,
    page_id uuid NOT NULL,
    asset_id uuid NOT NULL,
    provider_name text NOT NULL,
    provider_version text NOT NULL,
    provider_kind text NOT NULL CHECK (provider_kind IN ('actual','fixture')),
    request_id text,
    raw_payload text,
    layout jsonb,
    error_code text,
    started_at timestamptz NOT NULL DEFAULT now(),
    finished_at timestamptz,
    FOREIGN KEY (merchant_id,store_id,task_id,page_id) REFERENCES recognition_page(merchant_id,store_id,task_id,id),
    FOREIGN KEY (merchant_id,store_id,asset_id) REFERENCES source_asset(merchant_id,store_id,id)
);

CREATE INDEX recognition_ocr_attempt_page ON recognition_ocr_attempt(page_id,started_at);

CREATE TABLE recognition_review_item (
    id uuid PRIMARY KEY,
    merchant_id uuid NOT NULL,
    store_id uuid NOT NULL,
    task_id uuid NOT NULL,
    page_id uuid NOT NULL,
    source_region_id uuid NOT NULL,
    source_regions jsonb NOT NULL,
    raw_name text NOT NULL,
    normalized_name text NOT NULL,
    category_hint text,
    sales_hint text NOT NULL,
    reasons jsonb NOT NULL,
    state text NOT NULL DEFAULT 'draft' CHECK (state IN ('draft','confirmed','deferred','unreadable','deleted','saved')),
    edit jsonb NOT NULL,
    product_id uuid,
    version bigint NOT NULL DEFAULT 1,
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    FOREIGN KEY (merchant_id,store_id,task_id,page_id) REFERENCES recognition_page(merchant_id,store_id,task_id,id),
    FOREIGN KEY (merchant_id,store_id,source_region_id) REFERENCES recognition_region(merchant_id,store_id,id),
    FOREIGN KEY (merchant_id,store_id,product_id) REFERENCES product(merchant_id,store_id,id),
    UNIQUE (merchant_id,store_id,id),
    UNIQUE (page_id,source_region_id)
);

CREATE INDEX recognition_review_task ON recognition_review_item(task_id,page_id,state);

ALTER TABLE recognition_price_candidate
    ADD COLUMN review_item_id uuid,
    ADD COLUMN pairing_reason text,
    ADD COLUMN price_role text,
    ADD COLUMN suggested_spec text,
    ADD FOREIGN KEY (merchant_id,store_id,review_item_id) REFERENCES recognition_review_item(merchant_id,store_id,id);

CREATE INDEX recognition_price_review ON recognition_price_candidate(review_item_id);

CREATE TABLE recognition_review_audit (
    id uuid PRIMARY KEY,
    merchant_id uuid NOT NULL,
    store_id uuid NOT NULL,
    item_id uuid NOT NULL,
    actor_id uuid NOT NULL,
    action text NOT NULL,
    before_value jsonb NOT NULL,
    after_value jsonb NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now(),
    FOREIGN KEY (merchant_id,store_id,item_id) REFERENCES recognition_review_item(merchant_id,store_id,id),
    FOREIGN KEY (merchant_id,actor_id) REFERENCES tenant_user(merchant_id,id)
);
