-- 在已经完成七表初始化的目标库中执行一次。MySQL 8.0.13，DDL 隐式提交。
-- 客户端显式选择目标数据库，升级期间暂停写入。原有文章和账号数据保留。
CREATE TABLE reader_account (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    email VARCHAR(254) NOT NULL COMMENT '标准化的登录邮箱，仅本人可见',
    nickname VARCHAR(100) NULL COMMENT '验证邮箱后设置的公开昵称',
    password_hash VARCHAR(255) NULL COMMENT '激活后写入的慢哈希',
    status ENUM('PENDING','ACTIVE','DISABLED') NOT NULL DEFAULT 'PENDING',
    created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
    UNIQUE KEY uq_reader_email (email)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs COMMENT='读者账户，独立于站主账号';

CREATE TABLE reader_challenge (
    reader_id BIGINT NOT NULL,
    purpose ENUM('VERIFY','RESET') NOT NULL,
    code_hash CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    expires_at DATETIME(6) NOT NULL COMMENT '过期时间，UTC',
    PRIMARY KEY (reader_id,purpose),
    KEY idx_challenge_expiry (expires_at),
    CONSTRAINT fk_challenge_reader FOREIGN KEY (reader_id) REFERENCES reader_account (id) ON DELETE CASCADE
) ENGINE=InnoDB COMMENT='邮箱验证及密码重置的一次性凭证摘要';

CREATE TABLE reader_session (
    token_hash CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL PRIMARY KEY,
    reader_id BIGINT NOT NULL,
    account_revision DATETIME(6) NOT NULL COMMENT '签发时的账户版本',
    expires_at DATETIME(6) NOT NULL COMMENT '过期时间，UTC',
    KEY idx_reader_session (reader_id, expires_at),
    KEY idx_session_expiry (expires_at),
    CONSTRAINT fk_session_reader FOREIGN KEY (reader_id) REFERENCES reader_account (id) ON DELETE CASCADE
) ENGINE=InnoDB COMMENT='独立读者登录凭证，仅保存摘要';

CREATE TABLE article_comment (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    article_id BIGINT NOT NULL,
    reader_id BIGINT NOT NULL,
    body VARCHAR(2000) NOT NULL COMMENT '纯文本评论',
    status ENUM('PENDING','APPROVED','REJECTED','HIDDEN','WITHDRAWN') NOT NULL DEFAULT 'PENDING',
    created_at DATETIME(6) NOT NULL DEFAULT (UTC_TIMESTAMP(6)),
    updated_at DATETIME(6) NOT NULL DEFAULT (UTC_TIMESTAMP(6)),
    KEY idx_comment_article (article_id,status,id),
    KEY idx_comment_mine (reader_id,article_id,id),
    KEY idx_comment_queue (status,id),
    KEY idx_comment_frequency (reader_id,created_at),
    CONSTRAINT fk_comment_article FOREIGN KEY (article_id) REFERENCES article (id) ON DELETE RESTRICT,
    CONSTRAINT fk_comment_reader FOREIGN KEY (reader_id) REFERENCES reader_account (id) ON DELETE RESTRICT
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs COMMENT='文章评论与审核状态';

-- 先令旧行取明确的关闭值，再让新增草稿按类型决定初值，避免更新旧文章的修改时间。
ALTER TABLE article ADD COLUMN comments_open BOOLEAN NULL DEFAULT FALSE COMMENT '允许新增评论；新稿 NULL 跟随文章类型';
ALTER TABLE article ALTER COLUMN comments_open SET DEFAULT NULL;
