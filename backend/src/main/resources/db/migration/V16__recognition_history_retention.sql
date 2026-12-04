CREATE TABLE recognition_asset_cleanup (
    asset_id uuid PRIMARY KEY,
    object_key text,
    checked_at timestamptz
);

ALTER TABLE source_asset ADD COLUMN retained_recognition_evidence boolean NOT NULL DEFAULT false;
