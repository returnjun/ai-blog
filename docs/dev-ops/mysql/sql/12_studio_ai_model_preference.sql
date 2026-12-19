-- 每位站主仅保留一个模型偏好。回复序号只用于和现有记录比较先后，不关联会话或消息内容。
CREATE TABLE studio_ai_model_preference (
    owner_id BIGINT NOT NULL PRIMARY KEY,
    last_reply_id BIGINT NOT NULL,
    model_id VARCHAR(200) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL,
    CONSTRAINT fk_studio_model_preference_owner FOREIGN KEY (owner_id) REFERENCES admin_user(id) ON DELETE CASCADE
) ENGINE=InnoDB;
