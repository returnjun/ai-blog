-- 相册只授予专属照片地址的访问权，不改变媒体库中原文件的公开状态。
CREATE TABLE photo_album (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    owner_id BIGINT NOT NULL,
    title VARCHAR(80) NOT NULL,
    description VARCHAR(500) NOT NULL DEFAULT '',
    visibility VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL DEFAULT 'PRIVATE',
    version BIGINT NOT NULL DEFAULT 1,
    created_at DATETIME(6) NOT NULL DEFAULT (UTC_TIMESTAMP(6)),
    updated_at DATETIME(6) NOT NULL DEFAULT (UTC_TIMESTAMP(6)),
    KEY idx_album_owner (owner_id, updated_at DESC, id DESC),
    KEY idx_album_public (visibility, updated_at DESC, id DESC),
    CONSTRAINT fk_album_owner FOREIGN KEY (owner_id) REFERENCES admin_user(id) ON DELETE RESTRICT
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- 封面只能来自相册成员，显示顺序独立于媒体 ID。移除相册不删除媒体库文件。
CREATE TABLE photo_album_item (
    album_id BIGINT NOT NULL,
    media_id BIGINT NOT NULL,
    ordinal SMALLINT NOT NULL,
    caption VARCHAR(200) NOT NULL DEFAULT '',
    is_cover BOOLEAN NOT NULL DEFAULT FALSE,
    PRIMARY KEY (album_id, media_id),
    UNIQUE KEY uq_album_order (album_id, ordinal),
    KEY idx_album_photo (media_id),
    CONSTRAINT fk_album_item_parent FOREIGN KEY (album_id) REFERENCES photo_album(id) ON DELETE CASCADE,
    CONSTRAINT fk_album_item_media FOREIGN KEY (media_id) REFERENCES media_asset(id) ON DELETE RESTRICT
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
