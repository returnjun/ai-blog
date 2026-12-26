-- 同一浏览器在同一公开页面的短期计数窗口。只存摘要，已有累计数及重试回执保持原值。
CREATE TABLE site_page_view_window (
    visitor_key BINARY(32) NOT NULL,
    page_key BINARY(32) NOT NULL,
    last_counted_at DATETIME(6) NULL COMMENT '上次计入全站浏览量的 UTC 时间',
    PRIMARY KEY (visitor_key, page_key),
    KEY idx_view_window_expiry (last_counted_at)
) ENGINE=InnoDB COMMENT='公开页面短时重复浏览去重';
