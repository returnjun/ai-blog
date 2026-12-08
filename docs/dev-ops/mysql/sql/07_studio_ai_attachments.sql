-- 对话附件没有公开地址或媒体库记录。元数据和有序文件块在同一事务中写入。
ALTER TABLE studio_ai_conversation ADD UNIQUE KEY uq_studio_ai_conversation_owner_id (owner_id,id);

CREATE TABLE studio_ai_attachment (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    owner_id BIGINT NOT NULL,
    conversation_id BIGINT NULL,
    original_name VARCHAR(255) NOT NULL,
    mime_type VARCHAR(100) NOT NULL,
    byte_size INT UNSIGNED NOT NULL,
    created_at DATETIME(6) NOT NULL DEFAULT (UTC_TIMESTAMP(6)),
    KEY idx_studio_ai_attachment_owner (owner_id,conversation_id,id),
    KEY idx_studio_ai_attachment_expiry (conversation_id,created_at,id),
    CONSTRAINT ck_studio_ai_attachment_size CHECK (byte_size BETWEEN 1 AND 12582912),
    CONSTRAINT fk_studio_ai_attachment_owner FOREIGN KEY (owner_id) REFERENCES admin_user(id) ON DELETE CASCADE,
    CONSTRAINT fk_studio_ai_attachment_conversation FOREIGN KEY (owner_id,conversation_id)
        REFERENCES studio_ai_conversation(owner_id,id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- 256 KiB 一块，12 MiB 最多 48 块。上传和下载都不需要将整个大文件装入一个数据库包。
CREATE TABLE studio_ai_attachment_chunk (
    attachment_id BIGINT NOT NULL,
    part_no SMALLINT UNSIGNED NOT NULL,
    bytes MEDIUMBLOB NOT NULL,
    PRIMARY KEY (attachment_id,part_no),
    CONSTRAINT ck_studio_ai_chunk_number CHECK (part_no < 48),
    CONSTRAINT ck_studio_ai_chunk_size CHECK (OCTET_LENGTH(bytes) BETWEEN 1 AND 262144),
    CONSTRAINT fk_studio_ai_chunk_attachment FOREIGN KEY (attachment_id)
        REFERENCES studio_ai_attachment(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- 旧消息没有普通文件附件。保留原消息及旧请求的摘要。
ALTER TABLE studio_ai_message ADD COLUMN attachment_ids JSON NULL;
