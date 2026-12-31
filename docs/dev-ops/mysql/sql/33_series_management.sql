-- 在 32 后执行一次。历史专栏没有人工顺序，继续按发表时间倒序展示。
ALTER TABLE article_series ADD COLUMN series_version BIGINT NOT NULL DEFAULT 0;

-- 每篇文章最多属于一个专栏。单独存放位置，排序不会触发文章更新、改动时间或版本。
CREATE TABLE article_series_position (
    article_id BIGINT NOT NULL PRIMARY KEY,
    sort_index INT NOT NULL COMMENT '专栏内的位置，从 0 开始',
    CONSTRAINT fk_series_position_article FOREIGN KEY (article_id) REFERENCES article(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='手动排列的专栏文章';

-- 所有归属变化与专栏版本在同一事务生效，覆盖自动保存、定时、历史恢复和批量解除。
-- 普通文章编辑保留位置。转出后清除位置，再次加入时与新成员一起排在已排序文章之后。
DELIMITER $$
CREATE TRIGGER bi_article_series BEFORE INSERT ON article FOR EACH ROW
BEGIN
    IF NEW.series_id IS NOT NULL THEN
        UPDATE article_series SET series_version = series_version + 1
        WHERE id = NEW.series_id AND owner_id = NEW.owner_id;
    END IF;
END$$
CREATE TRIGGER bu_article_series BEFORE UPDATE ON article FOR EACH ROW
BEGIN
    IF NOT (OLD.series_id <=> NEW.series_id) THEN
        UPDATE article_series SET series_version = series_version + 1
        WHERE id IN (OLD.series_id, NEW.series_id) AND owner_id = NEW.owner_id ORDER BY id;
        DELETE FROM article_series_position WHERE article_id = OLD.id;
    END IF;
END$$
CREATE TRIGGER ad_article_series AFTER DELETE ON article FOR EACH ROW
BEGIN
    IF OLD.series_id IS NOT NULL THEN
        UPDATE article_series SET series_version = series_version + 1 WHERE id = OLD.series_id;
    END IF;
END$$
DELIMITER ;
