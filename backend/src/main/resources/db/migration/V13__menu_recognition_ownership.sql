ALTER TABLE import_session
    ADD COLUMN menu_intent text,
    ADD COLUMN target_menu_id uuid,
    ADD COLUMN proposed_menu_name text,
    ADD FOREIGN KEY (merchant_id, store_id, target_menu_id) REFERENCES master_menu(merchant_id, store_id, id),
    ADD CONSTRAINT import_session_menu_intent_check CHECK (
        (menu_intent IS NULL AND target_menu_id IS NULL AND proposed_menu_name IS NULL)
        OR (menu_intent IS NOT NULL AND (
            (menu_intent = 'APPEND' AND target_menu_id IS NOT NULL AND proposed_menu_name IS NULL)
            OR (menu_intent = 'NEW_MENU' AND target_menu_id IS NULL)
        ))
    );

-- V7 added the unnamed check recognition_task_check for imported tasks.
ALTER TABLE recognition_task DROP CONSTRAINT recognition_task_check;
ALTER TABLE recognition_task
    ADD COLUMN creates_menu boolean NOT NULL DEFAULT false,
    ADD CONSTRAINT recognition_task_menu_binding_check CHECK (
        CASE WHEN creates_menu THEN import_session_id IS NOT NULL
             ELSE import_session_id IS NULL OR target_menu_id IS NOT NULL END
    );

CREATE INDEX recognition_task_recent_scope ON recognition_task (merchant_id, store_id, created_at DESC);
