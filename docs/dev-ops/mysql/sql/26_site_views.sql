-- 旧的文章阅读量有 30 分钟去重窗口，不用于推算全站浏览量。
ALTER TABLE site_visitor_total
    ADD COLUMN view_count BIGINT UNSIGNED NOT NULL DEFAULT 0 COMMENT '公开页面累计浏览次数';

-- 只为同一次页面打开的请求重试保留 24 小时回执，不记录访客标识、路径或来源。
CREATE TABLE site_page_view (
    view_id BINARY(16) NOT NULL PRIMARY KEY,
    recorded_at DATETIME(6) NOT NULL DEFAULT (UTC_TIMESTAMP(6)),
    KEY idx_page_view_expiry (recorded_at)
) ENGINE=InnoDB COMMENT='页面浏览上报的短期去重回执';
