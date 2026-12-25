-- 新建个人网站的专用数据库。已有空库可直接执行 personal_site_v1_7_tables.sql。
-- Compose 会先为应用账号创建同名空库并授权。已部署的数据库仅按需执行增量脚本。
CREATE DATABASE IF NOT EXISTS personal_site CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_as_cs;
