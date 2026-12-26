-- 所有 DATETIME 均存 UTC。已撤销的信仅保留请求占位，防止网络重试重新寄出。
CREATE TABLE future_letter (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    reader_id BIGINT NOT NULL,
    request_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    subject VARCHAR(80) NOT NULL,
    body TEXT NOT NULL,
    deliver_at DATETIME(6) NOT NULL,
    created_at DATETIME(6) NOT NULL DEFAULT (UTC_TIMESTAMP(6)),
    status ENUM('PENDING','SENDING','SENT','FAILED','CANCELLED') NOT NULL DEFAULT 'PENDING',
    sent_at DATETIME(6) NULL,
    attempts SMALLINT UNSIGNED NOT NULL DEFAULT 0,
    -- 首次到期、失败重试或发送租约到期。终态不再调度。
    available_at DATETIME(6) NULL,
    UNIQUE KEY uq_letter_request(reader_id, request_id),
    KEY idx_letter_reader(reader_id, created_at DESC, id DESC),
    KEY idx_letter_due(available_at, id),
    CONSTRAINT fk_letter_reader FOREIGN KEY(reader_id) REFERENCES reader_account(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs;
