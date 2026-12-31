-- 已有站点执行一次。新站建库时尚无站主，首次建号后由 AdminBootstrap 执行同一条语句。
-- 沿用已有入口的归属与可见性，回收站中的记录也不重新创建。
INSERT INTO tool_catalog
    (owner_id, name, slug, description, entry_url, visibility, status, sort_order, published_at)
SELECT owner.id, item.name, item.slug, item.description, item.entry_url, 'PUBLIC', 'PUBLISHED',
       item.sort_order, UTC_TIMESTAMP(6)
FROM (SELECT id FROM admin_user WHERE status = 'ENABLED' ORDER BY id LIMIT 1) AS owner
CROSS JOIN (
    SELECT '番茄专注钟' AS name, 'focus' AS slug, '/tools/focus' AS entry_url, 0 AS sort_order,
           '设好专注和休息的时长，开始一轮番茄钟。切到站内其他页面也能看到剩余时间。' AS description
    UNION ALL
    SELECT '未来的一封信', 'future-letter', '/tools/future-letter', 1,
           '写下今天的心情，选一个未来的日子。到了约定的时间，信会寄到你的邮箱。'
) AS item
LEFT JOIN tool_catalog AS existing
       ON existing.slug = item.slug OR existing.entry_url = item.entry_url
WHERE existing.id IS NULL
ORDER BY item.sort_order;
