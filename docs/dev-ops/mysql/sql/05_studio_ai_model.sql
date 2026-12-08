-- 旧消息没有可靠的模型记录。保留 NULL，新请求写入网关的模型 ID。
ALTER TABLE studio_ai_turn
    ADD COLUMN model_id VARCHAR(200) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NULL;
