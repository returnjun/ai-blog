-- 在已选中的博客库运行一次。所有时间均为 UTC。
CREATE TABLE studio_ai_conversation (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    owner_id BIGINT NOT NULL,
    title VARCHAR(120) NOT NULL DEFAULT '新会话',
    updated_at DATETIME(6) NOT NULL DEFAULT (UTC_TIMESTAMP(6)),
    KEY idx_studio_ai_owner (owner_id, updated_at, id),
    CONSTRAINT fk_studio_conversation_owner FOREIGN KEY (owner_id) REFERENCES admin_user(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE studio_ai_turn (
    conversation_id BIGINT NOT NULL,
    request_id VARBINARY(512) NOT NULL,
    payload_digest BINARY(32) NOT NULL,
    state ENUM('RUNNING','DONE','FAILED') NOT NULL,
    lease CHAR(36) CHARACTER SET ascii COLLATE ascii_bin,
    expires_at DATETIME(6),
    PRIMARY KEY (conversation_id, request_id),
    KEY idx_studio_ai_running (conversation_id, state, expires_at),
    CONSTRAINT fk_studio_turn_conversation FOREIGN KEY (conversation_id)
        REFERENCES studio_ai_conversation(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE studio_ai_message (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    conversation_id BIGINT NOT NULL,
    request_id VARBINARY(512) NOT NULL,
    role ENUM('user','assistant') NOT NULL,
    content LONGTEXT NOT NULL,
    media_ids JSON NOT NULL,
    article_slug VARCHAR(160),
    created_at DATETIME(6) NOT NULL DEFAULT (UTC_TIMESTAMP(6)),
    UNIQUE KEY uq_studio_ai_message (conversation_id, request_id, role),
    KEY idx_studio_ai_history (conversation_id, id),
    CONSTRAINT fk_studio_message_turn FOREIGN KEY (conversation_id, request_id)
        REFERENCES studio_ai_turn(conversation_id, request_id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
