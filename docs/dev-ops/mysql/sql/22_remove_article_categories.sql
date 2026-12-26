-- 在 21 号迁移后执行一次。已有站点请停写并备份 category 表和 article 的 id、category_id。
-- 移除关联列不会执行文章 UPDATE 触发器，保留正文、类型、标签、版本及修改时间。
ALTER TABLE article
    DROP FOREIGN KEY fk_article_category,
    DROP INDEX idx_article_category,
    DROP COLUMN category_id;

-- 表上的 bi_category、bu_category 触发器随表删除。
DROP TABLE category;
DROP PROCEDURE validate_category;
