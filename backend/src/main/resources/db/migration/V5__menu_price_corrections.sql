CREATE TABLE correction_record (
    id uuid PRIMARY KEY,
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    version bigint NOT NULL DEFAULT 1 CHECK (version = 1),
    merchant_id uuid NOT NULL REFERENCES merchant(id),
    store_id uuid NOT NULL,
    product_id uuid NOT NULL,
    region_id uuid,
    candidate_id uuid,
    actor_id uuid NOT NULL,
    field_path text NOT NULL,
    before_value jsonb,
    after_value jsonb,
    FOREIGN KEY (merchant_id, store_id) REFERENCES store(merchant_id, id),
    FOREIGN KEY (merchant_id, store_id, product_id) REFERENCES product(merchant_id, store_id, id),
    FOREIGN KEY (merchant_id, store_id, region_id) REFERENCES recognition_region(merchant_id, store_id, id),
    FOREIGN KEY (merchant_id, store_id, candidate_id) REFERENCES recognition_price_candidate(merchant_id, store_id, id),
    FOREIGN KEY (merchant_id, actor_id) REFERENCES tenant_user(merchant_id, id)
);

CREATE INDEX correction_record_product ON correction_record(merchant_id, store_id, product_id, created_at);
