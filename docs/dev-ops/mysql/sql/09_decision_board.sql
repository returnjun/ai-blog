-- 读者和站主各自沿用原账号。决定日期为日历日期，实际写入时间按 UTC 记录。
CREATE TABLE big_decision (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    reader_id BIGINT NULL,
    admin_id BIGINT NULL,
    decided_on DATE NOT NULL,
    title VARCHAR(80) NOT NULL,
    detail VARCHAR(1000) NOT NULL DEFAULT '',
    created_at DATETIME(6) NOT NULL DEFAULT (UTC_TIMESTAMP(6)),
    removed_at DATETIME(6) NULL,
    CONSTRAINT chk_decision_author CHECK ((reader_id IS NULL) <> (admin_id IS NULL)),
    CONSTRAINT fk_decision_reader FOREIGN KEY (reader_id) REFERENCES reader_account (id),
    CONSTRAINT fk_decision_admin FOREIGN KEY (admin_id) REFERENCES admin_user (id),
    KEY idx_decision_board (removed_at,decided_on,id),
    KEY idx_decision_reader (reader_id,removed_at,decided_on,id),
    KEY idx_decision_admin (admin_id,removed_at,decided_on,id),
    KEY idx_decision_frequency (reader_id,created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs COMMENT='做个大决定 · 公开时间轴';

CREATE TABLE decision_comment (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    decision_id BIGINT NOT NULL,
    reader_id BIGINT NULL,
    admin_id BIGINT NULL,
    body VARCHAR(1000) NOT NULL,
    created_at DATETIME(6) NOT NULL DEFAULT (UTC_TIMESTAMP(6)),
    removed_at DATETIME(6) NULL,
    CONSTRAINT chk_decision_comment_author CHECK ((reader_id IS NULL) <> (admin_id IS NULL)),
    CONSTRAINT fk_decision_comment_parent FOREIGN KEY (decision_id) REFERENCES big_decision (id),
    CONSTRAINT fk_decision_comment_reader FOREIGN KEY (reader_id) REFERENCES reader_account (id),
    CONSTRAINT fk_decision_comment_admin FOREIGN KEY (admin_id) REFERENCES admin_user (id),
    KEY idx_decision_thread (decision_id,removed_at,id),
    KEY idx_decision_comment_frequency (reader_id,created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs COMMENT='决定下的公开留言';
