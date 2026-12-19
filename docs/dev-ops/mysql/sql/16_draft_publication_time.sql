-- 草稿可预设发表时展示的时间，既有文章保留原发布时间。此字段不触发定时发布。
ALTER TABLE article
    ADD COLUMN draft_published_at DATETIME(6) NULL COMMENT '草稿预设的发表时间，UTC，发布时转入 published_at 并清空';
