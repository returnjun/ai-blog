-- 每位站主有一份网关设置。密文包含随机 nonce 和认证标签，主密钥保留在数据库之外。
CREATE TABLE studio_ai_gateway (
    owner_id BIGINT NOT NULL PRIMARY KEY,
    endpoint VARCHAR(2048) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL,
    protocol VARCHAR(32) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    api_key_ciphertext BLOB NULL,
    default_model VARCHAR(200) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL,
    follow_last BOOLEAN NOT NULL,
    version BIGINT NOT NULL,
    CONSTRAINT fk_studio_gateway_owner FOREIGN KEY (owner_id) REFERENCES admin_user(id) ON DELETE CASCADE
) ENGINE=InnoDB;
