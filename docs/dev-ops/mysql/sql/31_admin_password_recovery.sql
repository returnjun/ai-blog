-- 在已完成 30 的站点库执行一次。既有联系邮箱未经验证，不能用于找回密码。
CREATE TABLE admin_recovery_email (
    admin_id BIGINT NOT NULL,
    email VARCHAR(254) NOT NULL COMMENT '站主已通过验证码验证的找回邮箱',
    verified_at DATETIME(6) NOT NULL DEFAULT (UTC_TIMESTAMP(6)) COMMENT '完成验证的 UTC 时间',
    PRIMARY KEY (admin_id),
    CONSTRAINT fk_admin_recovery_email_owner FOREIGN KEY (admin_id) REFERENCES admin_user(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs COMMENT='站主已验证的找回邮箱';

CREATE TABLE admin_recovery_challenge (
    admin_id BIGINT NOT NULL,
    purpose ENUM('BIND', 'RESET') NOT NULL COMMENT '绑定邮箱或重设密码',
    email VARCHAR(254) NOT NULL COMMENT '本次验证码的收件邮箱',
    account_revision DATETIME(6) NOT NULL COMMENT '签发时的 admin_user.updated_at',
    code_hash CHAR(60) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '验证码 BCrypt 哈希',
    attempts_left TINYINT UNSIGNED NOT NULL DEFAULT 5,
    created_at DATETIME(6) NOT NULL DEFAULT (UTC_TIMESTAMP(6)),
    expires_at DATETIME(6) NOT NULL,
    PRIMARY KEY (admin_id, purpose),
    CONSTRAINT fk_admin_recovery_code_owner FOREIGN KEY (admin_id) REFERENCES admin_user(id) ON DELETE CASCADE,
    CONSTRAINT chk_admin_recovery_attempts CHECK (attempts_left BETWEEN 0 AND 5),
    CONSTRAINT chk_admin_recovery_expiry CHECK (expires_at > created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs COMMENT='站主每种用途仅保留最近一次验证码';
