-- SEO 独立保存和校验版本。清空后保留记录，防止历史表单再次按初始版本写入。
CREATE TABLE article_seo (
    article_id BIGINT NOT NULL PRIMARY KEY,
    seo_title VARCHAR(120) NOT NULL DEFAULT '',
    seo_description VARCHAR(300) NOT NULL DEFAULT '',
    cover_alt VARCHAR(160) NOT NULL DEFAULT '',
    no_index BOOLEAN NOT NULL DEFAULT FALSE,
    seo_version BIGINT NOT NULL DEFAULT 1,
    seo_updated_at DATETIME(6) NOT NULL DEFAULT (UTC_TIMESTAMP(6)),
    CONSTRAINT fk_article_seo_article FOREIGN KEY (article_id) REFERENCES article(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs;

-- 仅记录实际公开过的网址与文章编号。从不根据草稿、私密内容或缺少可见性证据的历史版本推测。
-- 网址被重新公开使用时归属最后一次公开的文章，查询时再核对当前内容与旧地址是否仍被占用。
CREATE TABLE article_public_slug (
    slug VARCHAR(160) NOT NULL PRIMARY KEY,
    article_id BIGINT NOT NULL,
    KEY idx_public_slug_article (article_id),
    CONSTRAINT fk_public_slug_article FOREIGN KEY (article_id) REFERENCES article(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs;

INSERT INTO article_public_slug (slug, article_id)
SELECT slug, id FROM article WHERE status = 'PUBLISHED' AND visibility = 'PUBLIC' AND deleted_at IS NULL;

-- 手工、AI、定时发布、恢复和导入都在文章写入事务中更新公开地址。
DELIMITER $$
CREATE TRIGGER ai_article_public_slug AFTER INSERT ON article FOR EACH ROW
BEGIN
    IF NEW.status = 'PUBLISHED' AND NEW.visibility = 'PUBLIC' AND NEW.deleted_at IS NULL THEN
        INSERT INTO article_public_slug (slug, article_id) VALUES (NEW.slug, NEW.id)
        ON DUPLICATE KEY UPDATE article_id = NEW.id;
    END IF;
END$$

CREATE TRIGGER au_article_public_slug AFTER UPDATE ON article FOR EACH ROW
BEGIN
    IF NEW.status = 'PUBLISHED' AND NEW.visibility = 'PUBLIC' AND NEW.deleted_at IS NULL
       AND (OLD.slug <> NEW.slug OR OLD.status <> 'PUBLISHED'
            OR OLD.visibility <> 'PUBLIC' OR OLD.deleted_at IS NOT NULL) THEN
        INSERT INTO article_public_slug (slug, article_id) VALUES (NEW.slug, NEW.id)
        ON DUPLICATE KEY UPDATE article_id = NEW.id;
    END IF;
END$$
DELIMITER ;
