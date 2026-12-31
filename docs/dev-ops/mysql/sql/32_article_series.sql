-- 在 31 号迁移后执行一次。已有文章不分配专栏，保留类型、标签、版本和发表时间。
CREATE TABLE article_series (
    id BIGINT NOT NULL AUTO_INCREMENT,
    owner_id BIGINT NOT NULL,
    name VARCHAR(60) NOT NULL COMMENT '站主自定义的专栏名称',
    created_at DATETIME(6) NOT NULL DEFAULT (UTC_TIMESTAMP(6)),
    PRIMARY KEY (id),
    UNIQUE KEY uk_series_owner_name (owner_id, name),
    UNIQUE KEY uk_series_id_owner (id, owner_id),
    CONSTRAINT fk_series_owner FOREIGN KEY (owner_id) REFERENCES admin_user(id) ON DELETE RESTRICT
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs COMMENT='文章专栏';

-- 复合外键保证文章与专栏属于同一位站主。NULL 表示普通文章。
ALTER TABLE article
    ADD COLUMN series_id BIGINT NULL COMMENT '所属专栏，可不选',
    ADD KEY idx_article_series_owner (series_id, owner_id),
    ADD CONSTRAINT fk_article_series_owner FOREIGN KEY (series_id, owner_id)
        REFERENCES article_series(id, owner_id) ON DELETE RESTRICT;
