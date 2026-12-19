-- 每次明确保存前的文章版本。归属随文章核验，删除对话不影响文章版本。
CREATE TABLE article_revision (
    article_id BIGINT NOT NULL,
    version INT NOT NULL,
    title VARCHAR(200) NOT NULL,
    snapshot JSON NOT NULL,
    saved_at DATETIME(6) NOT NULL DEFAULT (UTC_TIMESTAMP(6)),
    PRIMARY KEY (article_id, version),
    CONSTRAINT fk_revision_article FOREIGN KEY (article_id) REFERENCES article(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- 模型生成的待确认改动与本轮任务一起提交。手动预览不依赖对话。
CREATE TABLE studio_article_review (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    owner_id BIGINT NOT NULL,
    conversation_id BIGINT,
    request_id VARBINARY(512),
    operation VARCHAR(40) NOT NULL,
    article_id BIGINT,
    base_version INT,
    proposed JSON,
    state ENUM('PENDING','APPLIED','DISMISSED') NOT NULL DEFAULT 'PENDING',
    result_version INT,
    created_at DATETIME(6) NOT NULL DEFAULT (UTC_TIMESTAMP(6)),
    UNIQUE KEY uq_review_turn (conversation_id,request_id),
    KEY idx_review_expire (state,created_at),
    CONSTRAINT fk_review_owner FOREIGN KEY (owner_id) REFERENCES admin_user(id) ON DELETE CASCADE,
    CONSTRAINT fk_review_conversation FOREIGN KEY (owner_id,conversation_id)
        REFERENCES studio_ai_conversation(owner_id,id) ON DELETE CASCADE,
    CONSTRAINT fk_review_turn FOREIGN KEY (conversation_id,request_id)
        REFERENCES studio_ai_turn(conversation_id,request_id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
