-- 首页友链从空表开始。公开列表与站主列表共用排序，隐藏时仍保留网址和顺序。
CREATE TABLE friend_link (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    owner_id BIGINT NOT NULL,
    name VARCHAR(60) NOT NULL,
    url VARCHAR(1000) NOT NULL,
    -- utf8mb4 长网址可能超过索引长度。按规范化后的完整网址判重，保留路径大小写。
    url_digest BINARY(32) GENERATED ALWAYS AS (UNHEX(SHA2(url, 256))) STORED,
    description VARCHAR(160) NOT NULL DEFAULT '',
    sort_order SMALLINT UNSIGNED NOT NULL DEFAULT 0,
    visible BOOLEAN NOT NULL DEFAULT TRUE,
    version BIGINT NOT NULL DEFAULT 1,
    created_at DATETIME(6) NOT NULL DEFAULT (UTC_TIMESTAMP(6)),
    updated_at DATETIME(6) NOT NULL DEFAULT (UTC_TIMESTAMP(6)),
    UNIQUE KEY uq_friend_link_url (owner_id, url_digest),
    KEY idx_friend_link_public (visible, sort_order, id),
    KEY idx_friend_link_owner (owner_id, sort_order, id),
    CONSTRAINT fk_friend_link_owner FOREIGN KEY (owner_id) REFERENCES admin_user(id) ON DELETE RESTRICT
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
