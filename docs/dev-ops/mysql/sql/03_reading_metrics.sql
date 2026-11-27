-- 在已选中的博客库执行一次，兼容 MySQL 8.0.13。历史阅读量从零开始。
-- 累计数与会过期的匿名统计独立保存，不更新 article 的版本或时间。
CREATE TABLE article_read_total (
    article_id BIGINT NOT NULL PRIMARY KEY,
    view_count BIGINT NOT NULL DEFAULT 0 COMMENT '按三十分钟窗口累计的阅读次数',
    CONSTRAINT fk_read_total_article FOREIGN KEY (article_id) REFERENCES article(id) ON DELETE CASCADE
) ENGINE=InnoDB COMMENT='文章累计阅读次数';

CREATE TABLE article_read_window (
    article_id BIGINT NOT NULL,
    visitor_key CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '随机浏览器标识的 SHA-256 摘要',
    last_counted_at DATETIME(6) NULL COMMENT '上次计入阅读量的 UTC 时间，只有心跳时为空',
    last_seen_at DATETIME(6) NOT NULL COMMENT '此文章最近一次前台活动的 UTC 时间',
    PRIMARY KEY (article_id, visitor_key),
    KEY idx_read_article_online (article_id, last_seen_at),
    KEY idx_read_window_expiry (last_seen_at),
    CONSTRAINT fk_read_window_article FOREIGN KEY (article_id) REFERENCES article(id) ON DELETE CASCADE
) ENGINE=InnoDB COMMENT='文章阅读去重与本文在线窗口';

CREATE TABLE site_presence (
    visitor_key CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL PRIMARY KEY,
    last_seen_at DATETIME(6) NOT NULL COMMENT '全站最近一次前台活动的 UTC 时间',
    KEY idx_site_presence_expiry (last_seen_at)
) ENGINE=InnoDB COMMENT='近期访问公开页面的浏览器';
