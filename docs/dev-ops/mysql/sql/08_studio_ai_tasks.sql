-- Only explicitly accepted asynchronous turns are queued. Historical records are left untouched.
ALTER TABLE studio_ai_conversation
    ADD COLUMN initial_request_id VARBINARY(512) NULL,
    ADD UNIQUE KEY uq_studio_initial_request (owner_id,initial_request_id);
ALTER TABLE studio_ai_turn
    MODIFY COLUMN state ENUM('RUNNING','DONE','FAILED','QUEUED') NOT NULL,
    ADD COLUMN task_action ENUM('CHAT','PUBLISH') NULL,
    ADD COLUMN task_article_type VARCHAR(16) NULL,
    ADD COLUMN task_attempt INT UNSIGNED NULL,
    ADD COLUMN task_error VARCHAR(500) NULL,
    ADD COLUMN task_queued_at DATETIME(6) NULL,
    ADD KEY idx_studio_ai_dispatch (state,task_queued_at,expires_at);
