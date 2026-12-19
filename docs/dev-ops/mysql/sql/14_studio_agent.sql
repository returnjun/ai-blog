-- 保留已有任务与重试语义。仅 AUTO 的已完成轮次有结构化续办上下文，随对话删除。
ALTER TABLE studio_ai_turn
    MODIFY COLUMN task_action ENUM('CHAT','PUBLISH','AUTO') NULL,
    ADD COLUMN agent_state JSON NULL;
