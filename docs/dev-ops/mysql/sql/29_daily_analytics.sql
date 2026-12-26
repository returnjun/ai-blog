-- 停止旧版写入，备份后在已完成 28 的库执行一次。使用 UTC 保存时间，由应用按站点时区划分自然日。
ALTER TABLE site_visitor
    ADD COLUMN last_counted_at DATETIME(6) NULL COMMENT '最近一次计入访客人次的 UTC 时间',
    ADD KEY idx_daily_visitor_expiry (last_counted_at),
    COMMENT='按站点自然日去重的浏览器摘要';
ALTER TABLE site_visitor_total
    ADD COLUMN home_view_count BIGINT UNSIGNED NOT NULL DEFAULT 0 COMMENT '启用分项后的首页累计浏览',
    ADD COLUMN article_view_count BIGINT UNSIGNED NOT NULL DEFAULT 0 COMMENT '含迁移前阅读的文章累计浏览',
    COMMENT='累计访客人次、总浏览、首页浏览和文章阅读';

START TRANSACTION;
-- 旧访客没有最后访问时间。迁移当日保守地将已计入总数的浏览器视为已记录，下一自然日可正常计入。
UPDATE site_visitor SET last_counted_at = UTC_TIMESTAMP(6) WHERE last_counted_at IS NULL;
-- 已有总浏览可能包含文章阅读，不能再次相加。对于从未补过历史阅读的旧库，保证总量不小于文章阅读。
UPDATE site_visitor_total
SET article_view_count = (SELECT COALESCE(SUM(view_count), 0) FROM article_read_total)
WHERE id = 1;
UPDATE site_visitor_total SET view_count = GREATEST(view_count, article_view_count) WHERE id = 1;
COMMIT;
