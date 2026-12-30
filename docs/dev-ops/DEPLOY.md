# 博客发布与迁移

运行包的两个相邻目录为 `blog` 和 `blog-front`。包内不含用户数据、上传文件、服务密码或外部服务密钥。以下路径从 `blog` 目录算起。使用源码时先用 JDK 17、Maven 3.9.x 在该目录执行 `mvn -pl blog-app -am clean package`。运行包已包含 JAR，可直接使用。

## 先确定数据来源

- 新站可以初始化空库。在进程环境中同时设置 `PERSONAL_SITE_ADMIN_USERNAME` 和 `PERSONAL_SITE_ADMIN_PASSWORD`，首次启动时创建站主。密码至少 12 个字符，UTF-8 最多 72 字节。登录验证后移除这两个变量并重启，已建账号保留。
- 搬迁旧站时，先停写并保留一份独立、可恢复的备份。备份完整的 MySQL `personal_site` 库，包括表、数据、触发器、存储过程与函数，以及后端工作目录下的 `data/uploads`。如配置了 `PERSONAL_SITE_UPLOAD_DIR`，以配置路径为准。使用本地模型主密钥时另存 `data/private/studio-gateway.key`。使用 `PERSONAL_SITE_AI_MASTER_KEY` 时在新环境提供相同的值。
- 在空的目标数据库恢复完整备份，核对例程与触发器的 DEFINER 在目标 MySQL 可用。已有数据只补尚未执行的迁移。本版后续迁移为 22 移除分类、23 改为评论直接发布、24 增加累计访客、25 增加首页友链、26 增加全站浏览量、27 增加同页浏览去重、28 增加 SEO 与网址历史、29 改为按日统计访客和浏览、30 按两项之和校准总浏览、31 新增站主找回邮箱和验证码、32 新增文章专栏、33 增加专栏管理和文章排序、34 增加作品和工具发布时间、35 导入内置工具，每步只执行一次。执行前停掉旧应用。已有 `article.category_id` 列则先核实 22，以 `article_comment.status` 默认值变为 `PUBLISHED` 核实 23。切勿在当前站点重放初始化。
- 若已完成 23 且尚无 `site_visitor` 和 `site_visitor_total`，在 `personal_site` 库执行 `docs/dev-ops/mysql/sql/24_site_visitors.sql`。仅在第 24 步完成时核对 `SELECT visitor_count, (SELECT COUNT(*) FROM site_visitor) AS distinct_visitors FROM site_visitor_total WHERE id = 1` 返回一行且两数一致。迁移只计入当时在线的浏览器。后续迁移站点时一并备份这两张表。
- 已完成 24 且没有 `friend_link` 表的旧站，在 `personal_site` 库执行一次 `docs/dev-ops/mysql/sql/25_friend_links.sql`。首次建表不会添加友链。启动新版 Java 和 Node 后，检查 `GET /api/v1/friend-links` 返回空数组，`/admin/friend-links` 可直接打开。
- 已完成 25 的旧站若没有 `site_visitor_total.view_count` 和 `site_page_view`，在 `personal_site` 库执行一次 `docs/dev-ops/mysql/sql/26_site_views.sql`。完成后续迁移并启动新版后确认 `GET /api/v1/analytics/site` 同时返回 `siteVisitors` 和 `siteViews`。该脚本将新增的全站浏览量初始化为零，保留已有访客和文章阅读量。
- 迁移已补录历史文章阅读的站点时，使用补录后的完整数据库备份。历史阅读已纳入文章分项。恢复后按现有版本补齐后续迁移，切勿重跑补录或再加上当前的文章阅读量。
- 已完成 26 且没有 `site_page_view_window` 的旧站，在 `personal_site` 库执行一次 `docs/dev-ops/mysql/sql/27_site_page_view_window.sql`。该迁移只建空表，保留原累计值。继续完成后续迁移后启动新版。
- 已完成 27 的旧站，先停写并完整备份，包含触发器。用支持 `DELIMITER` 的 MySQL 客户端，选中站点数据库，以有建表和创建触发器权限的账号执行 [28_article_seo.sql](mysql/sql/28_article_seo.sql)。检查 `article_seo`、`article_public_slug` 两张表与 `ai_article_public_slug`、`au_article_public_slug` 两个触发器。全新 Docker 卷自动执行。已导入包含这两张表及触发器的整库备份时跳过。初次迁移仅记录当时公开的网址，之后的地址变更自动记录。
- 已完成 28 且尚无 `site_visitor_total.home_view_count` 的站点，在停写并完整备份后，使用 MySQL 客户端选中站点库，执行一次 [29_daily_analytics.sql](mysql/sql/29_daily_analytics.sql)。已含 29 的备份和全新 Docker 卷跳过。该脚本保留旧总量，文章分项读取已有文章阅读合计，不重复相加。若旧总量低于文章阅读，则补足差额。无法还原历史首页次数，首页分项从零开始。旧访客无时间戳，迁移当天对已登记的浏览器不再新增人次。此后只保留当天去重凭据，访客累计量从汇总表读取。
- 已完成 29 的旧站，先备份并核对 `site_visitor_total`。执行 [30_reconcile_view_totals.sql](mysql/sql/30_reconcile_view_totals.sql) 将 `view_count` 校准为 `home_view_count + article_view_count`，不再计入旧口径下无法归类的浏览。该脚本只更新汇总行，保留访客人次、首页浏览和每篇文章的阅读量。全新 Docker 卷会自动执行。
- 已完成 30 的旧站，执行 [31_admin_password_recovery.sql](mysql/sql/31_admin_password_recovery.sql) 新建 `admin_recovery_email` 和 `admin_recovery_challenge` 两张表。全新 Docker 卷自动执行。该脚本保留既有账号和密码，联系邮箱不会自动成为找回邮箱。站主应在仍能登录时，通过写作台验证并绑定找回邮箱。发信沿用已配置的 SMTP。
- 已完成 31 的旧站停写并备份后，选中站点库执行一次 [32_article_series.sql](mysql/sql/32_article_series.sql)。新增 `article_series` 表和可空的 `article.series_id`，复合外键确保专栏与文章属于同一站主。初次迁移后检查 `SELECT COUNT(*) FROM article WHERE series_id IS NOT NULL` 为 0，文章总数不变。继续执行第 33 至 35 号迁移后再更新 Java 与 Node。首次启用专栏时，`GET /api/v1/series` 返回空数组。
- 已完成 32 的旧站，先停写并备份含触发器的完整数据库，记录 `SELECT id, series_id FROM article ORDER BY id`。用支持 `DELIMITER` 的 MySQL 客户端选中站点库，以有修改表、建表及创建触发器权限的账号执行一次 [33_series_management.sql](mysql/sql/33_series_management.sql)。核对 `article_series.series_version`、`article_series_position` 和 `bi_article_series`、`bu_article_series`、`ad_article_series` 三个触发器，确认迁移前后文章归属一致。初始位置表为空，已有专栏仍按发表时间倒序。全新 Docker 卷已包含 32、33 两步。
- 已完成 33 的旧站先停写并完成上述备份。记录 `project`、`tool_catalog` 的行数、版本及更新时间，用有 ALTER、TRIGGER 和数据读写权限的账号执行一次 [34_showcase_publication_time.sql](mysql/sql/34_showcase_publication_time.sql)。已发布和已下线条目优先采用最早的发布足迹，缺少足迹时采用创建时间，草稿保持空值。核对两表的版本、更新时间不变，`published_at` 和 `draft_published_at` 已创建，两个临时回填触发器已移除。
- 继续执行 [35_pocket_tools.sql](mysql/sql/35_pocket_tools.sql)。番茄专注钟和未来的一封信归首位启用的站主，首次导入时间作为发布时间。若网址标识或访问入口已存在，包括私密条目与回收站，跳过对应条目。新站由首次创建站主时自动导入。更新 Java 与 Node 后核对 `GET /api/v1/projects`、`GET /api/v1/tools` 的 `publishedAt`、首页入口和写作台内的目录。
- 新版后端与前端一起更新。检查 `GET /api/v1/analytics/site` 的 `siteVisitors`、`siteViews`、`homeViews`、`articleViews`。确认 `siteViews = homeViews + articleViews`。在独立测试站同一天打开首页和两篇文章并重复刷新，预期增量分别是 1、3、1、2。站点日界使用 `site_timezone`。
- 保留原站和首次备份直到验收完成。验收时关闭旧实例的定时任务，避免两端同时发信或发文。回滚时先停写，再用同一时间点的数据、文件、旧代码和密钥恢复。不要用旧应用直接连接已迁移的库。

## 方案一　Java 和 Node 分别运行

1. 准备 MySQL 8.0、Java 17、Node.js 22。提取音频需要 ffmpeg 和 ffprobe，提取 PDF 文字需要 pdftotext。空库按 `docs/dev-ops/mysql/init.sql` 列出的顺序在 MySQL 客户端执行 SQL 文件。脚本中的 `/opt/personal-site/sql` 是容器路径，直接部署时对应 `docs/dev-ops/mysql/sql`。为该库准备独立应用用户，默认账号 `blog`。
2. 给 Java 进程传入 `PERSONAL_SITE_DB_PASSWORD`。默认连接本机 3306 的 `personal_site`，可以设置 `SPRING_DATASOURCE_URL` 与 `SPRING_DATASOURCE_USERNAME` 覆盖。建议将上传目录配置为固定绝对路径。保持 Java 工作目录固定，以便继续读取密钥和日志。
3. 从 `blog` 目录启动 Java。应用只监听回环地址，转发头仅由同机 Node 重建。

```sh
java -jar blog-app/target/blog-app.jar --spring.profiles.active=prod --server.address=127.0.0.1 --server.forward-headers-strategy=framework
```

4. 在另一进程中运行 `node ../blog-front/server.mjs`，不需要安装 npm 包。默认使用本机 5173 端口，后端地址为 `http://127.0.0.1:8091`。可用 `HOST`、`PORT` 与 `BACKEND_ORIGIN` 修改。直接启动时由进程管理器提供变量，Java 和 Node 不自动读取 Compose 的 .env。

## 方案二　Docker Compose

1. 使用带 `--wait` 的 Docker Compose v2。复制 `docs/dev-ops/.env.example` 到同目录的 `.env`。分别设置数据库管理密码和博客账号密码，首次建号时取消示例中对应两行的注释并填写。文件仅对部署账号开放。保留两个相邻目录的结构，或将 `BLOG_FRONT_DIR` 设为前端的绝对路径。
2. 新站从 `blog` 执行 `sh docs/dev-ops/app/start.sh`。Windows 可在 `docs/dev-ops` 执行 `docker compose -f docker-compose-app.yml up --build -d --wait --wait-timeout 240`。数据库只在空卷上按顺序初始化。已有卷修改 .env 不会自动修改 MySQL 内部密码。默认只有本机 5173 端口对外提供入口。
3. 如需恢复旧站，先只启动独立目标项目的 MySQL，保持新应用停止。新卷会先创建空站结构，在受控的目标库中用完整备份恢复，检查表、数据、触发器和迁移版本，再把上传文件与密钥复制到对应卷后启动应用。请勿把新卷当成原来的开发库。
4. 保持 Compose 项目名称与位置稳定。命名卷 `mysql-data`、`uploads`、`private`、`logs` 分别存放数据库、媒体、模型主密钥和日志。切换机器前单独备份，常规停止使用 `sh docs/dev-ops/app/stop.sh`，勿删除卷。前端为只读挂载，更新 server.mjs 后需重建 web 容器或重启并确认挂载内容已更新。

## HTTPS、邮件和验收

- 生产域名由反向代理终止 TLS，转发到本机 Node。将 `PUBLIC_ORIGIN` 设为浏览器实际访问的源，例如 `https://blog.example.com`，保留非默认端口。反代需保留原始 Host，覆盖 X-Real-IP，并把 HTTP 跳转至 HTTPS。设置 `TRUSTED_PROXY_IP` 为 Node 实际看到的前置代理对端地址，容器中可能是网桥地址。未配置时按 TCP 对端限流。不要把 Node 或 Java 内部监听端口直接开放到公网。
- HTTPS 下把 `SERVER_SERVLET_SESSION_COOKIE_SECURE` 与 `PERSONAL_SITE_READER_SECURE_COOKIE` 设为 true。纯 HTTP 本机验证时先不设这两项及 PUBLIC_ORIGIN。上传请求需允许 26 MB 请求体，长对话按需给反代留足 300 秒响应时间。不要缓存登录、读者、评论与管理接口。
- 同步部署 `blog-front/package.json`、`server.mjs`、`seo.mjs` 和完整 `public/`。反向代理把页面、`/robots.txt` 和 `/sitemap.xml` 一并转给 Node，保留正式 Host。关闭将所有路径重写成静态 index.html 的规则。多域名时统一跳转至与 `PUBLIC_ORIGIN` 一致的 HTTPS 域名。
- 发布后检查抓取规则、站点地图及文章原始 HTML。确保规范网址和分享图片使用正式域名，正文不依赖脚本，旧网址返回 301，已下架文章返回 404。站点地图会动态反映发布和收录选择。可在搜索引擎站长平台验证域名并提交 `/sitemap.xml`。[Google 关于站点地图的说明](https://developers.google.com/search/docs/crawling-indexing/sitemaps/overview?hl=zh-cn)解释了发现网页与实际收录的区别。
- 注册、找回密码和未来信需要 SMTP。按邮件服务商配置发件人、账号、授权码、端口和 TLS 方式，正式开放前用自己的邮箱验证收件。模型服务如需启用，配置可从应用访问的服务地址和凭据。容器中的 127.0.0.1 仅指容器自身。
- 检查 `/api/v1/settings` 返回 200 和 `0000`，打开首页、文章、相册及 `/admin/comments`。确认登录、保存草稿、上传与访问权限、评论发表和撤回正常，再重启并核对图片、文章及模型配置。迁移旧站时比对文章数、媒体数和文件大小。实际域名证书、邮件投递和外部模型连接须在目标环境另验。
