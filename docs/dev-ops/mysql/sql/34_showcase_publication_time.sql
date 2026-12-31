-- 停止写入后执行。旧资料优先采用可查到的首次发布足迹，没有足迹的用创建时间。
-- 草稿只保存预设，发布时间不参与公开目录排序，也不触发定时任务。
ALTER TABLE project
    ADD COLUMN published_at DATETIME(6) NULL COMMENT '作品标注的发布时间，UTC',
    ADD COLUMN draft_published_at DATETIME(6) NULL COMMENT '草稿预设发布时间，UTC';
ALTER TABLE tool_catalog
    ADD COLUMN published_at DATETIME(6) NULL COMMENT '工具标注的发布时间，UTC',
    ADD COLUMN draft_published_at DATETIME(6) NULL COMMENT '草稿预设发布时间，UTC';

-- 原有的 bu_* 触发器自动更新 updated_at。仅在此次回填时保留原值，避免改变后台排序。
CREATE TRIGGER backfill_project_time BEFORE UPDATE ON project FOR EACH ROW FOLLOWS bu_project
    SET NEW.updated_at = IF(NEW.version = OLD.version, OLD.updated_at, NEW.updated_at);
UPDATE project p LEFT JOIN (
    SELECT owner_id, resource_id, MIN(occurred_at) AS first_time
    FROM studio_activity WHERE action = 'PROJECT_PUBLISH' GROUP BY owner_id, resource_id
) a ON a.owner_id = p.owner_id AND a.resource_id = p.id
SET p.published_at = COALESCE(a.first_time, p.created_at)
WHERE p.status IN ('PUBLISHED','OFFLINE') AND p.published_at IS NULL;
DROP TRIGGER backfill_project_time;

CREATE TRIGGER backfill_tool_time BEFORE UPDATE ON tool_catalog FOR EACH ROW FOLLOWS bu_tool_catalog
    SET NEW.updated_at = IF(NEW.version = OLD.version, OLD.updated_at, NEW.updated_at);
UPDATE tool_catalog t LEFT JOIN (
    SELECT owner_id, resource_id, MIN(occurred_at) AS first_time
    FROM studio_activity WHERE action = 'TOOL_PUBLISH' GROUP BY owner_id, resource_id
) a ON a.owner_id = t.owner_id AND a.resource_id = t.id
SET t.published_at = COALESCE(a.first_time, t.created_at)
WHERE t.status IN ('PUBLISHED','OFFLINE') AND t.published_at IS NULL;
DROP TRIGGER backfill_tool_time;
