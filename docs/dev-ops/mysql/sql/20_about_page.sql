-- 只关闭已有「关于我」页面的评论，保留正文、版本、发表时间和历史留言。
-- 与其他评论开关操作一样，已有的 bu_article 触发器会记录这次修改的时间。
UPDATE article
SET comments_open = FALSE
WHERE slug = 'about' AND comments_open = TRUE;
