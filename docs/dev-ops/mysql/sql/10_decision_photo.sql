-- 配图随决定公开或撤回，读者无需获得站主媒体库的写权限。
CREATE TABLE decision_photo (
    decision_id BIGINT NOT NULL,
    position_no TINYINT UNSIGNED NOT NULL,
    storage_provider VARCHAR(20) NOT NULL,
    bucket VARCHAR(128) NULL,
    object_key TEXT NOT NULL,
    mime_type VARCHAR(32) NOT NULL,
    byte_size BIGINT UNSIGNED NOT NULL,
    PRIMARY KEY (decision_id, position_no),
    CONSTRAINT fk_decision_photo_parent FOREIGN KEY (decision_id) REFERENCES big_decision (id),
    CONSTRAINT chk_decision_photo_order CHECK (position_no BETWEEN 1 AND 4),
    CONSTRAINT chk_decision_photo_type CHECK (mime_type IN ('image/jpeg', 'image/png')),
    CONSTRAINT chk_decision_photo_size CHECK (byte_size BETWEEN 1 AND 8388608)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs COMMENT='做个大决定 · 配图';
