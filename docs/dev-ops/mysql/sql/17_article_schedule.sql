-- 定时发布独立于记录日期和草稿的展示时间。旧稿没有预约，升级不会改变可见性。
ALTER TABLE article
    ADD COLUMN scheduled_at DATETIME(6) NULL COMMENT '预约发布时间，UTC',
    ADD COLUMN scheduled_media JSON NULL COMMENT '预约时批准公开的媒体 ID 数组',
    ADD COLUMN schedule_failed BOOLEAN NOT NULL DEFAULT FALSE COMMENT '本次预约失败，等待重新安排或取消',
    ADD INDEX idx_article_due (schedule_failed, deleted_at, scheduled_at, id);
