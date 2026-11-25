-- 个人网站第一版 · MySQL 8.0.13 · 2026-11-25
-- 在新建的空 personal_site 库中使用 mysql 客户端按批执行，遇错即停。
-- 新库可先执行同目录的 00_create_personal_site.sql。此文件中的 DDL 会隐式提交。
-- 任一同名对象冲突会报错；若中途失败，先核对库中已创建的对象。
--
-- 时间点按 UTC 存储；调用方也应以 UTC 写入 published_at 和 deleted_at 等时间点。
-- 公开文章须同时满足 status = 'PUBLISHED'、visibility = 'PUBLIC'、deleted_at IS NULL。
-- 新稿可自动保存；已发布内容由应用在明确提交时更新，以旧 version 为条件并递增。
-- 封面、头像、图标由外键保护。正文引用 /media/{id}，保存与删除时由应用锁定相关媒体行，
-- 检查 READY、可见性、正文引用（包括草稿和回收站）。标签与技术栈由应用去空、去重。
-- 初始数据仅含站点配置，首个管理员由应用初始化创建。

SET NAMES utf8mb4 COLLATE utf8mb4_0900_as_cs;
USE personal_site;

CREATE TABLE admin_user (
    id BIGINT NOT NULL AUTO_INCREMENT COMMENT '管理员主键',
    username VARCHAR(50) NOT NULL COMMENT '唯一登录名，使用小写并去除首尾空格',
    password_hash VARCHAR(255) NOT NULL COMMENT '应用生成的密码哈希',
    nickname VARCHAR(100) NOT NULL DEFAULT '' COMMENT '显示昵称',
    email VARCHAR(150) COMMENT '联系邮箱',
    avatar_media_id BIGINT COMMENT '头像媒体 ID',
    status VARCHAR(16) NOT NULL DEFAULT 'ENABLED' COMMENT '账号状态，ENABLED 或 DISABLED',
    created_at DATETIME(6) NOT NULL DEFAULT (UTC_TIMESTAMP(6)) COMMENT '创建时间，UTC',
    updated_at DATETIME(6) NOT NULL DEFAULT (UTC_TIMESTAMP(6)) COMMENT '最后更新时间，UTC',
    PRIMARY KEY (id),
    UNIQUE KEY uq_admin_user_username (username),
    KEY idx_admin_user_avatar (avatar_media_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs COMMENT='站主管理员账号';

CREATE TABLE category (
    id BIGINT NOT NULL AUTO_INCREMENT COMMENT '分类主键',
    name VARCHAR(100) NOT NULL COMMENT '唯一分类名称',
    slug VARCHAR(100) NOT NULL COMMENT '唯一分类网址标识，小写字母、数字和短横线',
    sort_order INT NOT NULL DEFAULT 0 COMMENT '展示顺序，数字越小越靠前',
    created_at DATETIME(6) NOT NULL DEFAULT (UTC_TIMESTAMP(6)) COMMENT '创建时间，UTC',
    updated_at DATETIME(6) NOT NULL DEFAULT (UTC_TIMESTAMP(6)) COMMENT '最后更新时间，UTC',
    PRIMARY KEY (id),
    UNIQUE KEY uq_category_name (name),
    UNIQUE KEY uq_category_slug (slug)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs COMMENT='一级文章主题分类';

CREATE TABLE media_asset (
    id BIGINT NOT NULL AUTO_INCREMENT COMMENT '媒体主键，也用于正文中的 /media/{id}',
    owner_id BIGINT NOT NULL COMMENT '所属管理员 ID',
    storage_provider VARCHAR(20) NOT NULL DEFAULT 'LOCAL' COMMENT '主存储位置类型，LOCAL、COS 或 ALIYUN_OSS',
    bucket VARCHAR(128) COMMENT '云存储桶名，本地文件取 NULL',
    object_key TEXT NOT NULL COMMENT '本地相对路径或云对象键，区分大小写',
    storage_location_hash BINARY(32) GENERATED ALWAYS AS (
        UNHEX(SHA2(CONCAT(HEX(storage_provider), ':', COALESCE(HEX(bucket), '-'), ':', object_key), 256))
    ) STORED COMMENT '数据库生成的主存储位置摘要，覆盖完整对象键，并区分空桶和无桶',
    original_name VARCHAR(255) NOT NULL COMMENT '上传时的原始文件名',
    mime_type VARCHAR(127) NOT NULL COMMENT '媒体 MIME 类型',
    size_bytes BIGINT NOT NULL DEFAULT 0 COMMENT '文件大小，单位为字节',
    width INT COMMENT '图像或视频宽度，单位为像素',
    height INT COMMENT '图像或视频高度，单位为像素',
    duration_ms BIGINT COMMENT '音视频时长，单位为毫秒',
    visibility VARCHAR(16) NOT NULL DEFAULT 'PRIVATE' COMMENT '访问范围，PUBLIC 或 PRIVATE',
    status VARCHAR(16) NOT NULL DEFAULT 'UPLOADING' COMMENT '文件状态，UPLOADING、READY 或 DELETING',
    created_at DATETIME(6) NOT NULL DEFAULT (UTC_TIMESTAMP(6)) COMMENT '创建时间，UTC',
    updated_at DATETIME(6) NOT NULL DEFAULT (UTC_TIMESTAMP(6)) COMMENT '最后更新时间，UTC',
    PRIMARY KEY (id),
    UNIQUE KEY uq_media_storage_location (storage_location_hash),
    KEY idx_media_owner_created (owner_id, created_at DESC, id DESC),
    CONSTRAINT fk_media_owner FOREIGN KEY (owner_id) REFERENCES admin_user (id) ON DELETE RESTRICT
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs COMMENT='图片、视频和附件的元数据与主存储位置';

ALTER TABLE admin_user
    ADD CONSTRAINT fk_admin_user_avatar FOREIGN KEY (avatar_media_id) REFERENCES media_asset (id) ON DELETE RESTRICT;

CREATE TABLE article (
    id BIGINT NOT NULL AUTO_INCREMENT COMMENT '文章主键',
    owner_id BIGINT NOT NULL COMMENT '所属管理员 ID',
    slug VARCHAR(160) NOT NULL COMMENT '唯一文章网址标识，回收站内保留',
    article_type VARCHAR(20) NOT NULL COMMENT '文章类型，TECH、LIFE、DIARY 或 PAGE',
    category_id BIGINT COMMENT '主题分类 ID，可不分类',
    title VARCHAR(200) NOT NULL DEFAULT '' COMMENT '文章标题，发布时必填',
    summary VARCHAR(500) COMMENT '手工填写的文章摘要',
    body_markdown LONGTEXT NOT NULL DEFAULT ('') COMMENT '当前 Markdown 正文，媒体使用 /media/{id} 引用',
    cover_media_id BIGINT COMMENT '封面媒体 ID',
    tags JSON NOT NULL DEFAULT (JSON_ARRAY()) COMMENT '文字标签数组，保存时去空、去重',
    visibility VARCHAR(16) NOT NULL DEFAULT 'PRIVATE' COMMENT '访问范围，PUBLIC 或 PRIVATE',
    status VARCHAR(20) NOT NULL DEFAULT 'DRAFT' COMMENT '发布状态，DRAFT、PUBLISHED 或 OFFLINE',
    content_date DATE COMMENT '内容对应的日期，例如日记日期',
    published_at DATETIME(6) COMMENT '首次发布或定稿时间，UTC',
    featured_rank INT COMMENT '首页精选排名，数字越小越靠前，NULL 表示未入选',
    version INT NOT NULL DEFAULT 0 COMMENT '乐观锁版本，保存时校验旧值并递增',
    deleted_at DATETIME(6) COMMENT '移入回收站的时间，UTC',
    created_at DATETIME(6) NOT NULL DEFAULT (UTC_TIMESTAMP(6)) COMMENT '创建时间，UTC',
    updated_at DATETIME(6) NOT NULL DEFAULT (UTC_TIMESTAMP(6)) COMMENT '最后更新时间，UTC',
    PRIMARY KEY (id),
    UNIQUE KEY uq_article_slug (slug),
    KEY idx_article_public_section (status, visibility, deleted_at, article_type, published_at DESC, id DESC),
    KEY idx_article_owner (owner_id),
    KEY idx_article_category (category_id),
    KEY idx_article_cover (cover_media_id),
    CONSTRAINT fk_article_owner FOREIGN KEY (owner_id) REFERENCES admin_user (id) ON DELETE RESTRICT,
    CONSTRAINT fk_article_category FOREIGN KEY (category_id) REFERENCES category (id) ON DELETE RESTRICT,
    CONSTRAINT fk_article_cover FOREIGN KEY (cover_media_id) REFERENCES media_asset (id) ON DELETE RESTRICT
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs COMMENT='技术、生活、日记与独立页面';

CREATE TABLE project (
    id BIGINT NOT NULL AUTO_INCREMENT COMMENT '作品主键',
    owner_id BIGINT NOT NULL COMMENT '所属管理员 ID',
    name VARCHAR(200) NOT NULL DEFAULT '' COMMENT '作品名称，发布时必填',
    slug VARCHAR(160) NOT NULL COMMENT '唯一作品网址标识，回收站内保留',
    summary VARCHAR(500) COMMENT '作品简介',
    body_markdown LONGTEXT NOT NULL DEFAULT ('') COMMENT '作品 Markdown 详情，可包含媒体与相关文章链接',
    cover_media_id BIGINT COMMENT '封面媒体 ID',
    tech_stack JSON NOT NULL DEFAULT (JSON_ARRAY()) COMMENT '技术栈文字数组，保存时去空、去重',
    repository_url TEXT COMMENT '源码仓库地址',
    demo_url TEXT COMMENT '在线演示地址',
    development_stage VARCHAR(20) NOT NULL DEFAULT 'DEVELOPING' COMMENT '开发阶段，DEVELOPING、COMPLETED、MAINTAINING 或 ARCHIVED',
    status VARCHAR(20) NOT NULL DEFAULT 'DRAFT' COMMENT '展示状态，DRAFT、PUBLISHED 或 OFFLINE',
    featured_rank INT COMMENT '首页精选排名，数字越小越靠前，NULL 表示未入选',
    sort_order INT NOT NULL DEFAULT 0 COMMENT '作品列表顺序，数字越小越靠前',
    version INT NOT NULL DEFAULT 0 COMMENT '乐观锁版本，保存时校验旧值并递增',
    deleted_at DATETIME(6) COMMENT '移入回收站的时间，UTC',
    created_at DATETIME(6) NOT NULL DEFAULT (UTC_TIMESTAMP(6)) COMMENT '创建时间，UTC',
    updated_at DATETIME(6) NOT NULL DEFAULT (UTC_TIMESTAMP(6)) COMMENT '最后更新时间，UTC',
    PRIMARY KEY (id),
    UNIQUE KEY uq_project_slug (slug),
    KEY idx_project_owner (owner_id),
    KEY idx_project_cover (cover_media_id),
    CONSTRAINT fk_project_owner FOREIGN KEY (owner_id) REFERENCES admin_user (id) ON DELETE RESTRICT,
    CONSTRAINT fk_project_cover FOREIGN KEY (cover_media_id) REFERENCES media_asset (id) ON DELETE RESTRICT
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs COMMENT='作品介绍与展示设置';

CREATE TABLE tool_catalog (
    id BIGINT NOT NULL AUTO_INCREMENT COMMENT '工具目录主键',
    owner_id BIGINT NOT NULL COMMENT '所属管理员 ID',
    name VARCHAR(100) NOT NULL DEFAULT '' COMMENT '工具名称，发布时必填',
    slug VARCHAR(160) NOT NULL COMMENT '唯一工具网址标识，回收站内保留',
    description LONGTEXT NOT NULL DEFAULT ('') COMMENT '工具 Markdown 说明',
    icon_media_id BIGINT COMMENT '工具图标媒体 ID',
    entry_url TEXT COMMENT '站内路径或外部工具入口，发布时必填',
    visibility VARCHAR(16) NOT NULL DEFAULT 'PRIVATE' COMMENT '目录访问范围，PUBLIC 或 PRIVATE',
    status VARCHAR(20) NOT NULL DEFAULT 'DRAFT' COMMENT '展示状态，DRAFT、PUBLISHED 或 OFFLINE',
    sort_order INT NOT NULL DEFAULT 0 COMMENT '工具列表顺序，数字越小越靠前',
    version INT NOT NULL DEFAULT 0 COMMENT '乐观锁版本，保存时校验旧值并递增',
    deleted_at DATETIME(6) COMMENT '移入回收站的时间，UTC',
    created_at DATETIME(6) NOT NULL DEFAULT (UTC_TIMESTAMP(6)) COMMENT '创建时间，UTC',
    updated_at DATETIME(6) NOT NULL DEFAULT (UTC_TIMESTAMP(6)) COMMENT '最后更新时间，UTC',
    PRIMARY KEY (id),
    UNIQUE KEY uq_tool_catalog_slug (slug),
    KEY idx_tool_catalog_owner (owner_id),
    KEY idx_tool_catalog_icon (icon_media_id),
    CONSTRAINT fk_tool_catalog_owner FOREIGN KEY (owner_id) REFERENCES admin_user (id) ON DELETE RESTRICT,
    CONSTRAINT fk_tool_catalog_icon FOREIGN KEY (icon_media_id) REFERENCES media_asset (id) ON DELETE RESTRICT
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs COMMENT='工具说明、入口与展示顺序';

CREATE TABLE site_setting (
    setting_key VARCHAR(100) NOT NULL COMMENT '站点配置名称',
    setting_value JSON NOT NULL COMMENT '配置值，保留字符串、数字等 JSON 类型',
    updated_at DATETIME(6) NOT NULL DEFAULT (UTC_TIMESTAMP(6)) COMMENT '最后更新时间，UTC',
    PRIMARY KEY (setting_key)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs COMMENT='网站配置，每个配置项一行';

-- MySQL 8.0.13 尚不执行 CHECK。写入和更新共用以下校验过程。
DELIMITER $$

CREATE PROCEDURE validate_slug(IN p_slug VARCHAR(160))
NO SQL SQL SECURITY INVOKER
BEGIN
    IF CHAR_LENGTH(p_slug) = 0
        OR REGEXP_LIKE(p_slug, '[^a-z0-9-]|^-|-$|--', 'c') THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'slug must contain lowercase ASCII words separated by single hyphens';
    END IF;
END$$

CREATE PROCEDURE validate_text_array(IN p_items JSON)
NO SQL SQL SECURITY INVOKER
BEGIN
    DECLARE item_index INT DEFAULT 0;
    DECLARE item_count INT;
    IF p_items IS NULL OR JSON_TYPE(p_items) <> 'ARRAY' THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'tags and tech_stack must be arrays of strings';
    END IF;
    SET item_count = JSON_LENGTH(p_items);
    WHILE item_index < item_count DO
        IF JSON_TYPE(JSON_EXTRACT(p_items, CONCAT('$[', item_index, ']'))) <> 'STRING' THEN
            SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'tags and tech_stack accept only string elements';
        END IF;
        SET item_index = item_index + 1;
    END WHILE;
END$$

CREATE PROCEDURE validate_visibility(IN p_visibility VARCHAR(16))
NO SQL SQL SECURITY INVOKER
BEGIN
    IF BINARY p_visibility NOT IN ('PUBLIC', 'PRIVATE') THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'visibility must be PUBLIC or PRIVATE';
    END IF;
END$$

CREATE PROCEDURE validate_content_fields(IN p_slug VARCHAR(160), IN p_status VARCHAR(20), IN p_version INT)
NO SQL SQL SECURITY INVOKER
BEGIN
    CALL validate_slug(p_slug);
    IF BINARY p_status NOT IN ('DRAFT', 'PUBLISHED', 'OFFLINE') THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'status must be DRAFT, PUBLISHED or OFFLINE';
    END IF;
    IF p_version < 0 THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'version must be nonnegative';
    END IF;
END$$

CREATE PROCEDURE validate_admin_user(IN p_username VARCHAR(50), IN p_password_hash VARCHAR(255), IN p_status VARCHAR(16))
NO SQL SQL SECURITY INVOKER
BEGIN
    IF CHAR_LENGTH(p_username) = 0 OR BINARY p_username <> BINARY LOWER(TRIM(p_username)) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'username must be nonempty, trimmed and lowercase';
    END IF;
    IF CHAR_LENGTH(TRIM(p_password_hash)) = 0 THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'password_hash must be nonempty';
    END IF;
    IF BINARY p_status NOT IN ('ENABLED', 'DISABLED') THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'admin_user.status must be ENABLED or DISABLED';
    END IF;
END$$

CREATE PROCEDURE validate_category(IN p_name VARCHAR(100), IN p_slug VARCHAR(100), IN p_sort_order INT)
NO SQL SQL SECURITY INVOKER
BEGIN
    CALL validate_slug(p_slug);
    IF CHAR_LENGTH(p_name) = 0 OR BINARY p_name <> BINARY TRIM(p_name) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'category.name must be nonempty and trimmed';
    END IF;
    IF p_sort_order < 0 THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'category.sort_order must be nonnegative';
    END IF;
END$$

CREATE PROCEDURE validate_media_asset(
    IN p_storage_provider VARCHAR(20), IN p_bucket VARCHAR(128), IN p_object_key TEXT,
    IN p_original_name VARCHAR(255), IN p_mime_type VARCHAR(127), IN p_size_bytes BIGINT,
    IN p_width INT, IN p_height INT, IN p_duration_ms BIGINT,
    IN p_visibility VARCHAR(16), IN p_status VARCHAR(16)
)
NO SQL SQL SECURITY INVOKER
BEGIN
    CALL validate_visibility(p_visibility);
    IF BINARY p_storage_provider NOT IN ('LOCAL', 'COS', 'ALIYUN_OSS') THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'unsupported storage_provider';
    END IF;
    IF (BINARY p_storage_provider = 'LOCAL' AND p_bucket IS NOT NULL)
        OR (BINARY p_storage_provider IN ('COS', 'ALIYUN_OSS') AND (p_bucket IS NULL OR CHAR_LENGTH(TRIM(p_bucket)) = 0)) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'LOCAL requires a NULL bucket; cloud storage requires a nonempty bucket';
    END IF;
    IF CHAR_LENGTH(p_object_key) = 0 OR BINARY p_object_key <> BINARY TRIM(p_object_key)
        OR BINARY LEFT(p_object_key, 1) = '/' THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'object_key must be nonempty, trimmed and relative';
    END IF;
    IF CHAR_LENGTH(TRIM(p_original_name)) = 0 OR CHAR_LENGTH(TRIM(p_mime_type)) = 0 THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'original_name and mime_type must be nonempty';
    END IF;
    IF p_size_bytes < 0 OR p_duration_ms < 0 THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'size_bytes and duration_ms must be nonnegative';
    END IF;
    IF (p_width IS NULL) <> (p_height IS NULL) OR p_width <= 0 OR p_height <= 0 THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'width and height must both be NULL or both be positive';
    END IF;
    IF BINARY p_status NOT IN ('UPLOADING', 'READY', 'DELETING') THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'media_asset.status must be UPLOADING, READY or DELETING';
    END IF;
END$$

CREATE PROCEDURE validate_article(
    IN p_slug VARCHAR(160), IN p_article_type VARCHAR(20), IN p_title VARCHAR(200),
    IN p_tags JSON, IN p_visibility VARCHAR(16), IN p_status VARCHAR(20),
    IN p_published_at DATETIME(6), IN p_featured_rank INT, IN p_version INT
)
NO SQL SQL SECURITY INVOKER
BEGIN
    CALL validate_content_fields(p_slug, p_status, p_version);
    CALL validate_visibility(p_visibility);
    CALL validate_text_array(p_tags);
    IF BINARY p_article_type NOT IN ('TECH', 'LIFE', 'DIARY', 'PAGE') THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'unsupported article_type';
    END IF;
    IF BINARY p_status = 'PUBLISHED' AND (CHAR_LENGTH(TRIM(p_title)) = 0 OR p_published_at IS NULL) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'a published article requires title and published_at';
    END IF;
    IF p_featured_rank < 0 THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'article.featured_rank must be nonnegative';
    END IF;
END$$

CREATE PROCEDURE validate_project(
    IN p_slug VARCHAR(160), IN p_name VARCHAR(200), IN p_tech_stack JSON, IN p_development_stage VARCHAR(20),
    IN p_status VARCHAR(20), IN p_featured_rank INT, IN p_sort_order INT, IN p_version INT
)
NO SQL SQL SECURITY INVOKER
BEGIN
    CALL validate_content_fields(p_slug, p_status, p_version);
    CALL validate_text_array(p_tech_stack);
    IF BINARY p_development_stage NOT IN ('DEVELOPING', 'COMPLETED', 'MAINTAINING', 'ARCHIVED') THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'unsupported development_stage';
    END IF;
    IF BINARY p_status = 'PUBLISHED' AND CHAR_LENGTH(TRIM(p_name)) = 0 THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'a published project requires name';
    END IF;
    IF p_sort_order < 0 OR p_featured_rank < 0 THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'project.sort_order and featured_rank must be nonnegative';
    END IF;
END$$

CREATE PROCEDURE validate_tool_catalog(
    IN p_slug VARCHAR(160), IN p_name VARCHAR(100), IN p_entry_url TEXT, IN p_visibility VARCHAR(16),
    IN p_status VARCHAR(20), IN p_sort_order INT, IN p_version INT
)
NO SQL SQL SECURITY INVOKER
BEGIN
    CALL validate_content_fields(p_slug, p_status, p_version);
    CALL validate_visibility(p_visibility);
    IF BINARY p_status = 'PUBLISHED'
        AND (CHAR_LENGTH(TRIM(p_name)) = 0 OR p_entry_url IS NULL OR CHAR_LENGTH(TRIM(p_entry_url)) = 0) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'a published tool requires name and entry_url';
    END IF;
    IF p_sort_order < 0 THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'tool_catalog.sort_order must be nonnegative';
    END IF;
END$$

CREATE TRIGGER bi_admin_user BEFORE INSERT ON admin_user FOR EACH ROW
    CALL validate_admin_user(NEW.username, NEW.password_hash, NEW.status)$$

CREATE TRIGGER bu_admin_user BEFORE UPDATE ON admin_user FOR EACH ROW
BEGIN
    CALL validate_admin_user(NEW.username, NEW.password_hash, NEW.status);
    SET NEW.updated_at = UTC_TIMESTAMP(6);
END$$

CREATE TRIGGER bi_category BEFORE INSERT ON category FOR EACH ROW
    CALL validate_category(NEW.name, NEW.slug, NEW.sort_order)$$

CREATE TRIGGER bu_category BEFORE UPDATE ON category FOR EACH ROW
BEGIN
    CALL validate_category(NEW.name, NEW.slug, NEW.sort_order);
    SET NEW.updated_at = UTC_TIMESTAMP(6);
END$$

CREATE TRIGGER bi_media_asset BEFORE INSERT ON media_asset FOR EACH ROW
    CALL validate_media_asset(NEW.storage_provider, NEW.bucket, NEW.object_key, NEW.original_name, NEW.mime_type,
        NEW.size_bytes, NEW.width, NEW.height, NEW.duration_ms, NEW.visibility, NEW.status)$$

CREATE TRIGGER bu_media_asset BEFORE UPDATE ON media_asset FOR EACH ROW
BEGIN
    CALL validate_media_asset(NEW.storage_provider, NEW.bucket, NEW.object_key, NEW.original_name, NEW.mime_type,
        NEW.size_bytes, NEW.width, NEW.height, NEW.duration_ms, NEW.visibility, NEW.status);
    SET NEW.updated_at = UTC_TIMESTAMP(6);
END$$

CREATE TRIGGER bi_article BEFORE INSERT ON article FOR EACH ROW
    CALL validate_article(NEW.slug, NEW.article_type, NEW.title, NEW.tags, NEW.visibility, NEW.status,
        NEW.published_at, NEW.featured_rank, NEW.version)$$

CREATE TRIGGER bu_article BEFORE UPDATE ON article FOR EACH ROW
BEGIN
    CALL validate_article(NEW.slug, NEW.article_type, NEW.title, NEW.tags, NEW.visibility, NEW.status,
        NEW.published_at, NEW.featured_rank, NEW.version);
    SET NEW.updated_at = UTC_TIMESTAMP(6);
END$$

CREATE TRIGGER bi_project BEFORE INSERT ON project FOR EACH ROW
    CALL validate_project(NEW.slug, NEW.name, NEW.tech_stack, NEW.development_stage,
        NEW.status, NEW.featured_rank, NEW.sort_order, NEW.version)$$

CREATE TRIGGER bu_project BEFORE UPDATE ON project FOR EACH ROW
BEGIN
    CALL validate_project(NEW.slug, NEW.name, NEW.tech_stack, NEW.development_stage,
        NEW.status, NEW.featured_rank, NEW.sort_order, NEW.version);
    SET NEW.updated_at = UTC_TIMESTAMP(6);
END$$

CREATE TRIGGER bi_tool_catalog BEFORE INSERT ON tool_catalog FOR EACH ROW
    CALL validate_tool_catalog(NEW.slug, NEW.name, NEW.entry_url, NEW.visibility, NEW.status,
        NEW.sort_order, NEW.version)$$

CREATE TRIGGER bu_tool_catalog BEFORE UPDATE ON tool_catalog FOR EACH ROW
BEGIN
    CALL validate_tool_catalog(NEW.slug, NEW.name, NEW.entry_url, NEW.visibility, NEW.status,
        NEW.sort_order, NEW.version);
    SET NEW.updated_at = UTC_TIMESTAMP(6);
END$$

CREATE TRIGGER bu_site_setting BEFORE UPDATE ON site_setting FOR EACH ROW
    SET NEW.updated_at = UTC_TIMESTAMP(6)$$

DELIMITER ;

-- 每项为独立的 JSON 标量，其中 page_size 为数字，其余为字符串。
INSERT INTO site_setting (setting_key, setting_value) VALUES
    ('site_name',             JSON_QUOTE('我的个人网站')),
    ('site_description',      JSON_QUOTE('记录技术、生活与思考')),
    ('page_size',             CAST('10' AS JSON)),
    ('site_timezone',         JSON_QUOTE('Asia/Shanghai')),
    ('media_default_storage', JSON_QUOTE('LOCAL'));
