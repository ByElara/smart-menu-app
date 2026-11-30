ALTER TABLE recognition_region ADD COLUMN preview_polygon jsonb
    CHECK (preview_polygon IS NULL OR jsonb_typeof(preview_polygon) = 'array');

CREATE TABLE recognition_semantic_attempt (
    id uuid PRIMARY KEY,
    merchant_id uuid NOT NULL,
    store_id uuid NOT NULL,
    task_id uuid NOT NULL,
    page_id uuid NOT NULL UNIQUE,
    model_id text NOT NULL,
    prompt_version text NOT NULL,
    contract_version text NOT NULL,
    provider text NOT NULL CHECK (provider IN ('qwen', 'fixture', 'rules')),
    status text NOT NULL CHECK (status IN ('running','succeeded','fallback','disabled','withheld','canceled')),
    request_id text,
    input_tokens integer CHECK (input_tokens >= 0),
    output_tokens integer CHECK (output_tokens >= 0),
    duration_ms bigint CHECK (duration_ms >= 0),
    error_code text,
    summary jsonb NOT NULL DEFAULT '{}' CHECK (jsonb_typeof(summary) = 'object'),
    started_at timestamptz NOT NULL DEFAULT now(),
    finished_at timestamptz,
    CHECK ((status='running') = (finished_at IS NULL)),
    FOREIGN KEY (merchant_id,store_id,task_id,page_id)
        REFERENCES recognition_page(merchant_id,store_id,task_id,id)
);

CREATE INDEX recognition_semantic_task ON recognition_semantic_attempt(merchant_id,store_id,task_id);
