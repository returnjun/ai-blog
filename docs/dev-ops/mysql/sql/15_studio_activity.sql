-- 写作台按站主记录成功的创作与管理操作。时间均为 UTC，不保存原稿、标题、对话或附件名。
CREATE TABLE studio_activity (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    owner_id BIGINT NOT NULL,
    action VARCHAR(32) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    resource_id BIGINT,
    occurred_at DATETIME(6) NOT NULL DEFAULT (UTC_TIMESTAMP(6)),
    KEY idx_activity_owner_time (owner_id, occurred_at, action),
    CONSTRAINT fk_activity_owner FOREIGN KEY (owner_id) REFERENCES admin_user(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- 随迁移仅回填一次。过去的文章发布日期可由站主回填，因此单独标识，不能据此推断当天改过稿。
-- 不以更新时间推断未知的改写次数。历史版本使用实际存档时间，没有作者归属的信息不回填。
INSERT INTO studio_activity (owner_id, action, resource_id, occurred_at)
    SELECT owner_id, 'ARTICLE_CREATE', id, created_at FROM article
    UNION ALL SELECT owner_id, 'ARTICLE_DATE', id, published_at FROM article
        WHERE published_at IS NOT NULL AND published_at <= UTC_TIMESTAMP(6)
    UNION ALL SELECT a.owner_id, 'ARTICLE_EDIT', r.article_id, r.saved_at
        FROM article_revision r JOIN article a ON a.id=r.article_id
    UNION ALL SELECT owner_id, 'ARTICLE_TRASH', id, deleted_at FROM article WHERE deleted_at IS NOT NULL
    UNION ALL SELECT owner_id, 'PROJECT_CREATE', id, created_at FROM project
    UNION ALL SELECT owner_id, 'TOOL_CREATE', id, created_at FROM tool_catalog
    UNION ALL SELECT owner_id, 'MEDIA_UPLOAD', id, created_at FROM media_asset
    UNION ALL SELECT owner_id, 'AI_ATTACHMENT', NULL, created_at FROM studio_ai_attachment
    UNION ALL SELECT c.owner_id, 'AI_TURN', NULL, m.created_at
        FROM studio_ai_message m JOIN studio_ai_conversation c ON c.id=m.conversation_id
        WHERE m.role='assistant';
