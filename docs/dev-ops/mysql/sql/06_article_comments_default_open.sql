-- 原列为可空；完成升级后重跑会保留站主之后的逐篇选择。
-- 在一次原子表结构变更中重新初始化开关，避免触发文章编辑时间的更新。
SET @comments_ddl = (
    SELECT IF(IS_NULLABLE = 'YES' OR NOT (COLUMN_DEFAULT <=> '1'),
        'ALTER TABLE article DROP COLUMN comments_open, ADD COLUMN comments_open BOOLEAN NOT NULL DEFAULT TRUE COMMENT ''是否接受新评论，可逐篇关闭''',
        'DO 0')
    FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'article' AND COLUMN_NAME = 'comments_open'
);

PREPARE comments_upgrade FROM @comments_ddl;
EXECUTE comments_upgrade;
DEALLOCATE PREPARE comments_upgrade;
