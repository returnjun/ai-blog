-- 保留匿名浏览器标识的摘要，不存账号、IP、访问时间或浏览路径。
-- 在线记录仍会清理。启用时只纳入当前在线的浏览器，不用文章阅读量推算历史人数。
CREATE TABLE site_visitor (
    visitor_key BINARY(32) NOT NULL PRIMARY KEY
) ENGINE=InnoDB COMMENT='已计入全站累计访客的浏览器摘要';

CREATE TABLE site_visitor_total (
    id TINYINT NOT NULL PRIMARY KEY,
    visitor_count BIGINT UNSIGNED NOT NULL
) ENGINE=InnoDB COMMENT='全站累计访客数，避免每次心跳扫描全部访客';

START TRANSACTION;
INSERT INTO site_visitor (visitor_key)
SELECT UNHEX(visitor_key) FROM site_presence
WHERE last_seen_at > UTC_TIMESTAMP(6) - INTERVAL 90 SECOND;
INSERT INTO site_visitor_total (id, visitor_count) SELECT 1, COUNT(*) FROM site_visitor;
COMMIT;
