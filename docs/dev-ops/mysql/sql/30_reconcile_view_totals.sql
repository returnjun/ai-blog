-- 仅在已完成 29 的库执行。旧总量还包含未分项的页面浏览，不能将差额推算为首页浏览。
-- 从同一行读取两个累计分项，和正常访问更新共用行锁。重复执行不会重复扣减。
UPDATE site_visitor_total
SET view_count = home_view_count + article_view_count
WHERE id = 1 AND view_count <> home_view_count + article_view_count;
