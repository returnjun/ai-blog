-- 22 号迁移之后停写并备份 article_comment。旧评论只有已经公开的可继续展示。
ALTER TABLE article_comment
    MODIFY status ENUM('PENDING','APPROVED','REJECTED','HIDDEN','WITHDRAWN',
                       'PUBLISHED','DELETED','ARCHIVED') NOT NULL DEFAULT 'PUBLISHED';

UPDATE article_comment
SET status = CASE WHEN status = 'APPROVED' THEN 'PUBLISHED' ELSE 'ARCHIVED' END
WHERE status IN ('APPROVED','PENDING','REJECTED','HIDDEN');

-- 撤回和删除保留记录，避免通过移除留言绕过每分钟的发送限额。
ALTER TABLE article_comment
    MODIFY status ENUM('PUBLISHED','WITHDRAWN','DELETED','ARCHIVED') NOT NULL DEFAULT 'PUBLISHED',
    RENAME INDEX idx_comment_queue TO idx_comment_status,
    COMMENT = '文章评论';
