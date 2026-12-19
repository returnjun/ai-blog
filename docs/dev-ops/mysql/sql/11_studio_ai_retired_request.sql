-- 首次投递没有会话 ID。删除后仅保留站主与不可逆的请求编号摘要，避免旧页面重新投递。
CREATE TABLE studio_ai_retired_request (
    owner_id BIGINT NOT NULL,
    request_hash BINARY(32) NOT NULL,
    PRIMARY KEY (owner_id, request_hash),
    CONSTRAINT fk_studio_retired_request_owner FOREIGN KEY (owner_id) REFERENCES admin_user(id) ON DELETE CASCADE
) ENGINE=InnoDB;
