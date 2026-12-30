<h1 align="center">春日部邮局</h1>

<p align="center">一个带 AI 写作台的个人博客。在这里写技术手记、整理相册，也给未来的自己寄一封信。</p>

<p align="center">
  <a href="#写作台">写作台</a> ·
  <a href="#手机阅读">手机阅读</a> ·
  <a href="#本地启动">本地启动</a> ·
  <a href="https://github.com/returnjun/blog-front">前端仓库</a> ·
  <a href="docs/api/openapi.yaml">OpenAPI</a> ·
  <a href="docs/dev-ops/DEPLOY.md">部署指南</a>
</p>

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/screenshots/snow.jpg">
  <img src="docs/screenshots/home.jpg" width="100%" alt="春日部邮局首页，红邮筒下方有文章手记、作品展柜、工具口袋和做个大决定四个入口">
</picture>

<p align="center"><a href="docs/screenshots/home.jpg">晴天</a> · <a href="docs/screenshots/snow.jpg">雪天</a>　｜　Java 17 · Spring Boot · MyBatis · MySQL · Node.js</p>

## 写作台

写第一篇面试笔记时，就能在编辑器里新建「实习面试」专栏。等几篇文章攒齐，再把简历准备、模拟面试和面试复盘排成一条阅读路线。**专栏顺序由你决定**，每篇文章都有独立网址。

| 写文章 | 整理专栏 |
| :--- | :--- |
| [![新建文章，在投递设置中创建并选中实习面试专栏](docs/screenshots/editor.png)](docs/screenshots/editor.png) | [![专栏管理，按阅读顺序排列四篇面试手记](docs/screenshots/series.png)](docs/screenshots/series.png) |
| 自动保存草稿，插入图片和视频。可以立即发布，也可以预约时间。 | 可以改名、移动文章或指定顺序。删除专栏后，文章保留原来的发布状态和可见性。 |

### 用对话管理博客

把 UTF-8 编码的 TXT 笔记拖进对话，请助手先整理草稿，再接着安排专栏顺序。上传照片后，也能用同一个对话管理相册。

> 帮我把这份笔记整理成技术草稿，保留我理解错的地方，先别发布。
>
> 把刚才那篇加入「博客开发手记」，排在第一篇。
>
> 把这次上传的照片放进新相册「冬日散步」，先设为私密。

| 管理专栏 | 管理相册 |
| :--- | :--- |
| [![写作台对话提供新建专栏、加入专栏和调整顺序等操作](docs/screenshots/agent-series.png)](docs/screenshots/agent-series.png) | [![写作台对话提供设置封面、添加照片、修改说明和公开相册等操作](docs/screenshots/agent-albums.png)](docs/screenshots/agent-albums.png) |

助手按当前任务加载工具。没要求公开的新稿默认保存为私密草稿。公开相册、删除相册或删除专栏时，助手会先列出影响范围，等待你单独确认。

## 手机阅读

| 找到文章 | 打开来信 | 开始专注 |
| :---: | :---: | :---: |
| [![按类型、专栏、关键词和标签筛选文章](docs/screenshots/posts.jpg)](docs/screenshots/posts.jpg) | [![文章正文、封面、标签和底部阅读进度](docs/screenshots/reader.jpg)](docs/screenshots/reader.jpg) | [![番茄专注钟显示 25 分钟倒计时及长短休息选项](docs/screenshots/focus.jpg)](docs/screenshots/focus.jpg) |

在[作品展柜](docs/screenshots/projects.jpg)按技术栈和开发阶段找项目，或打开[工具口袋](docs/screenshots/tools.jpg)写一封定时投递的邮件。读者可以注册、评论和回复，站主可以在后台查看阅读统计、管理友链和背景音乐。

## 本地启动

这个仓库提供 Java 后端。[blog-front](https://github.com/returnjun/blog-front) 提供访客网站、写作台和同源代理。下面的命令适用于 Windows PowerShell，需要 JDK 17、Maven 3.9.x（推荐）、MySQL 8.0 和 Node.js 18.11 或更高版本。

**1. 获取前后端代码**

```powershell
git clone https://github.com/returnjun/ai-blog.git blog
git clone https://github.com/returnjun/blog-front.git
cd blog
```

**2. 初始化 MySQL**

本地默认使用 `127.0.0.1:3306/personal_site`。新库先执行[建库脚本](docs/dev-ops/mysql/sql/00_create_personal_site.sql)和[基础七表](docs/dev-ops/mysql/sql/personal_site_v1_7_tables.sql)，再按顺序执行 [SQL 目录](docs/dev-ops/mysql/sql)中的 `02` 至 `35` 号迁移。已有库请先[备份、停写并核对版本](docs/dev-ops/DEPLOY.md)，只补尚未执行的脚本。

<details>
<summary>查看完整的 SQL 顺序、升级注意事项和可选的历史归档</summary>

Docker 新数据卷由 [init.sql](docs/dev-ops/mysql/init.sql) 加载下列脚本。宿主机请使用各文件的本地路径，按表格从上到下、每行从左到右执行一次。

| 顺序 | SQL 文件 |
| --- | --- |
| 建库 | [00 建库](docs/dev-ops/mysql/sql/00_create_personal_site.sql) · [01 基础七表](docs/dev-ops/mysql/sql/personal_site_v1_7_tables.sql) |
| 迁移 2–5 | [02 读者与评论](docs/dev-ops/mysql/sql/02_reader_discussion.sql) · [03 阅读统计](docs/dev-ops/mysql/sql/03_reading_metrics.sql) · [04 写作台 AI 会话](docs/dev-ops/mysql/sql/04_studio_ai.sql) · [05 对话模型记录](docs/dev-ops/mysql/sql/05_studio_ai_model.sql) |
| 迁移 6–9 | [06 默认开启文章评论](docs/dev-ops/mysql/sql/06_article_comments_default_open.sql) · [07 对话文件附件](docs/dev-ops/mysql/sql/07_studio_ai_attachments.sql) · [08 后台对话与发布](docs/dev-ops/mysql/sql/08_studio_ai_tasks.sql) · [09 做个大决定](docs/dev-ops/mysql/sql/09_decision_board.sql) |
| 迁移 10–13 | [10 决定配图](docs/dev-ops/mysql/sql/10_decision_photo.sql) · [11 首条请求防重](docs/dev-ops/mysql/sql/11_studio_ai_retired_request.sql) · [12 对话模型偏好](docs/dev-ops/mysql/sql/12_studio_ai_model_preference.sql) · [13 写作台改稿与历史版本](docs/dev-ops/mysql/sql/13_studio_article_review.sql) |
| 迁移 14–17 | [14 对话自动操作](docs/dev-ops/mysql/sql/14_studio_agent.sql) · [15 工作台创作足迹](docs/dev-ops/mysql/sql/15_studio_activity.sql) · [16 草稿预设发布时间](docs/dev-ops/mysql/sql/16_draft_publication_time.sql) · [17 定时发布](docs/dev-ops/mysql/sql/17_article_schedule.sql) |
| 迁移 18–21 | [18 站主模型连接](docs/dev-ops/mysql/sql/18_studio_gateway.sql) · [19 相册](docs/dev-ops/mysql/sql/19_photo_album.sql) · [20 关于我](docs/dev-ops/mysql/sql/20_about_page.sql) · [21 未来的一封信](docs/dev-ops/mysql/sql/21_future_letter.sql) |
| 迁移 22–25 | [22 移除文章分类](docs/dev-ops/mysql/sql/22_remove_article_categories.sql) · [23 文章评论直接发布](docs/dev-ops/mysql/sql/23_publish_article_comments.sql) · [24 全站累计访客](docs/dev-ops/mysql/sql/24_site_visitors.sql) · [25 首页友链](docs/dev-ops/mysql/sql/25_friend_links.sql) |
| 迁移 26–29 | [26 累计浏览量](docs/dev-ops/mysql/sql/26_site_views.sql) · [27 同页浏览去重](docs/dev-ops/mysql/sql/27_site_page_view_window.sql) · [28 文章 SEO 和公开网址记录](docs/dev-ops/mysql/sql/28_article_seo.sql) · [29 按日统计访问](docs/dev-ops/mysql/sql/29_daily_analytics.sql) |
| 迁移 30–33 | [30 按分项校准累计浏览量](docs/dev-ops/mysql/sql/30_reconcile_view_totals.sql) · [31 写作台找回邮箱](docs/dev-ops/mysql/sql/31_admin_password_recovery.sql) · [32 文章专栏](docs/dev-ops/mysql/sql/32_article_series.sql) · [33 专栏管理](docs/dev-ops/mysql/sql/33_series_management.sql) |
| 迁移 34–35 | [34 作品和工具发布时间](docs/dev-ops/mysql/sql/34_showcase_publication_time.sql) · [35 内置工具入库](docs/dev-ops/mysql/sql/35_pocket_tools.sql) |

已升级到第 18 号迁移的库，先执行 19 创建 `photo_album` 与 `photo_album_item` 两张表，媒体删除保护也依赖这两张表。再执行 20 关闭已有 `about` 页面评论，保留正文、版本、发表时间和历史留言。原先开启评论的页面会由数据库触发器更新修改时间。第 20 号迁移不会创建页面，也不会改动其他文章的评论开关。第 21 号迁移创建 `future_letter` 表，保存读者信件及投递状态。

执行第 22 号迁移前，停止旧版后端和其他写入进程，备份 `category` 表及 `SELECT id, category_id FROM article` 的查询结果。该迁移会删除分类表和文章的分类列，保留文章、类型和标签。

执行第 23 号迁移前，停止旧版后端和其他写入进程并备份 `article_comment` 表。原已通过的评论转为 `PUBLISHED`，已撤回的仍为 `WITHDRAWN`。旧的待审、驳回和隐藏记录归档为 `ARCHIVED`，不会自动公开。完成迁移后同步部署新版前后端，再恢复写入。

本地站主建好后，可选用[2025 年下半年阅读归档](docs/dev-ops/mysql/sql/personal_site_archive_2025_h2.sql)填充首页、作品集和工具目录。脚本默认使用 `admin`，可在同一数据库连接中设置 `@archive_owner_login` 指定已有站主。重复执行会按网址标识跳过已导入的内容。

</details>

**3. 启动后端**

在项目根目录运行[启动脚本](start-local.ps1)。首次建号时按提示输入数据库密码、站主登录名和密码。

```powershell
.\start-local.ps1 -BootstrapAdmin
```

已有站主时直接运行 `.\start-local.ps1`。打开[公开设置接口](http://127.0.0.1:8091/api/v1/settings)检查后端是否可用。

**4. 启动前端**

另开一个终端，从后端仓库根目录进入相邻的前端目录。前端无需安装依赖。

```powershell
cd ../blog-front
npm start
```

打开[博客首页](http://127.0.0.1:5173/)或[站主写作台](http://127.0.0.1:5173/admin/)。需要 AI 功能时，在「对话 → 模型设置」配置服务地址、协议和 API Key。

<details>
<summary>查看环境变量、首次建号和 IDEA 启动说明</summary>

[启动脚本](start-local.ps1) 会隐藏密码输入。首次建号只在管理员表为空时进行，登录名统一为小写，密码至少 12 个字符且 UTF-8 长度最多 72 字节。用 `-Port` 切换本次监听端口，按 Ctrl+C 停止前台运行的服务。

在 IDEA 中直接运行 `daoha.top.Application` 时，将工作目录设为项目根目录。可以在运行配置的环境变量中设置 `PERSONAL_SITE_DB_PASSWORD`，也可以将 `PERSONAL_SITE_DB_PASSWORD=本机MySQL密码` 写入根目录下的 `config/application-dev.properties`。此文件仅用于本机开发，Git 会忽略它。修改后重新运行应用即可生效。

已有工作区如曾打包过后端内置网页，升级时可先保存所需的 `target/` 验收记录，停止旧服务后执行一次 `mvn -pl blog-app -am clean package -DskipTests`。Maven 会从当前源码重新生成资源与应用包。

| 环境变量 | 用途 |
|---|---|
| `PERSONAL_SITE_DB_PASSWORD` | MySQL 连接密码。数据库账号与 JDBC 地址可通过 `SPRING_DATASOURCE_USERNAME`、`SPRING_DATASOURCE_URL` 覆盖。 |
| `PERSONAL_SITE_ADMIN_USERNAME`、`PERSONAL_SITE_ADMIN_PASSWORD` | 首次初始化站主的登录名和密码；可由启动脚本询问。首次建号完成后，日常启动只需要数据库凭据。 |
| `PERSONAL_SITE_UPLOAD_DIR` | 本机媒体目录，对应配置项 `personal-site.upload-dir`。默认使用启动工作目录下的 `data/uploads`。 |

</details>

## 发布

参见[部署和迁移说明](docs/dev-ops/DEPLOY.md)。Java 与 Node 直接运行和 Docker Compose 共用同一份 JAR、前端文件和数据库结构。迁移现有博客时一并备份数据库、上传目录和模型主密钥。

## 开发参考

从 [应用入口](blog-app/src/main/java/daoha/top/Application.java) 看服务如何启动，从 [OpenAPI](docs/api/openapi.yaml) 查请求和响应。想给助手增加工具，可以先看 [StudioToolRegistry](blog-infrastructure/src/main/java/daoha/top/infrastructure/adapter/port/StudioToolRegistry.java)。

<details>
<summary>页面与接口 · 身份、文章、专栏、评论和媒体</summary>

## 页面与接口

站主可以从写作台右上角的「修改密码」更新自己的登录密码。登录后向 `PUT /api/v1/admin/password` 提交 `currentPassword` 和 `newPassword`。新密码至少 12 个 Unicode 字符，UTF-8 最多 72 字节，不能全为空白、含换行或与当前密码相同。更新成功后该站主全部写作台会话失效，读者登录不受影响。首次建号的环境变量不会覆盖已有密码。

请在仍能登录时，前往「站点设置 → 找回邮箱」，输入当前密码并完成邮件验证。写作台和读者复用现有 SMTP 配置，绑定与找回验证码分开存储。未绑定时无法用读者资料或发信地址找回站主密码。换绑成功前旧邮箱保持有效。登录页的「忘记密码？」需要站主账号与已绑定的邮箱。验证码 6 位数字，15 分钟有效，重发间隔 60 秒，输错 5 次后当前验证码失效。重置成功后需重新登录。

前端联调使用 [OpenAPI 3.0.3 接口文档](docs/api/openapi.yaml)。将该文件导入 Apifox、Postman 或本地 Swagger 工具即可查看参数、请求体、返回字段及错误。

独立前端的公开页面有 `/`、`/articles`、`/articles/{slug}`、`/projects`、`/projects/{slug}`、`/tools`、`/tools/focus`、`/tools/future-letter`、`/catalog/tools/{slug}`、`/albums`、`/albums/{id}` 和 `/about`。“关于我”读取 slug 为 `about` 的公开独立页面。工具目录详情中的访问入口可以指向独立工具。Markdown 正文支持本地媒体地址 `/media/{id}`，浏览器渲染时关闭原始 HTML。

以下业务接口以 `/api/v1` 为前缀，媒体库文件使用独立路径 `/media/{id}`。JSON 响应使用 `{code, info, data}`，分页数据使用 `{items, total}`，相册列表直接返回数组。

| 模块 | 公开入口 | 写作台入口与操作 |
|---|---|---|
| 内容 `content` | `GET /articles` 支持类型、专栏、精确标签、关键词、发布日期和分页，只读取摘要列；`GET /articles/{slug}` 返回正文。 | `/admin/articles` 创建草稿、分页；`/{id}` 查看、保存；`PUT /{id}/autosave` 自动保存草稿；`POST /{id}/{publish\|offline\|trash\|restore}` 变更状态。 |
| 展示 `showcase` | `GET /projects`、`GET /tools` 及各自的 `/{slug}` 详情。作品可按开发阶段、技术栈筛选。 | `/admin/projects`、`/admin/tools` 支持草稿、修改、上下线、回收和恢复。项目阶段与发布状态独立；工具目录另有公开或私密属性。 |
| 媒体 `media` | `GET /media/{id}` 返回已就绪的公开文件；登录的所有者也可读取自己的已就绪私密文件。 | `GET /admin/media` 分页，`POST /admin/media` 用 multipart 的 `file` 字段上传；`PUT /admin/media/{id}/visibility` 改可见性，`DELETE /admin/media/{id}` 删除。 |
| 相册 `media` | `GET /albums` 列出公开相册，`GET /albums/{id}` 返回详情，`GET /albums/{id}/photos/{mediaId}` 读取照片或封面。 | `GET /admin/albums` 列出本人相册，`POST /admin/albums` 创建，`GET`、`PUT`、`DELETE /admin/albums/{id}` 查看、整体保存或删除。 |
| 创作足迹 `activity` | `GET /activity` 读取近 30 天的每日操作次数。 | `GET /admin/activity` 查看本人逐日操作分类，可选年份。 |
| 背景音乐 | `GET /music` 依序返回已公开的可用曲目。音频从 `/media/{id}` 读取，支持单段字节范围。 | `POST /admin/music/upload` 上传私密音频。用 `GET /admin/music` 读取歌单与音频库，`PUT /admin/music` 提交版本、完整曲目顺序和要更改的文件权限。 |
| 身份 `identity` | 访客公开阅读无需登录。 | `POST /admin/session` 登录，`GET /admin/session` 查询当前身份，`DELETE /admin/session` 退出。会话使用服务端签发的 HttpOnly Cookie；后台请求核对账号启用状态和会话版本。 |
| 读者 `identity` | `/reader/registration` 发邮箱验证码，`/reader/verification` 设置昵称和密码。`/reader/session` 登录、查看或退出，`/reader/password/forgot` 和 `/reader/password/reset` 用于找回密码。 | 评论管理页按邮箱查询已验证读者，可停用或恢复账号。读者 Cookie 和站主 Cookie 单独撤销。 |
| 未来的一封信 `letter` | 读者登录后在 `/reader/future-letters` 用 `POST` 定时寄信、`GET` 分页查看。`GET /reader/future-letters/{id}` 到期拆信，`DELETE` 到期前撤销。 | 仅限读者本人，站主会话不能代替读者会话。 |
| 评论 `discussion` | `GET /articles/{slug}/comments` 阅读公开评论。读者登录后在 `/reader/articles/{slug}/comments` 用 `GET` 查看本人评论，用 `POST` 发表纯文本评论，发表后立即公开。用 `DELETE /reader/comments/{id}` 撤回本人评论。 | `GET /admin/comments` 分页列出自己文章下的公开评论。`DELETE /admin/comments/{id}` 删除不合适的评论。文章编辑页通过 `/admin/articles/{id}/comments/settings` 开关新评论。 |
| 统计 `analytics` | `GET /analytics/articles/{slug}` 查询累计阅读量、本文在线和全站在线；`GET /analytics/site` 查询全站在线、累计访客和累计浏览量。访客页面展示成功后向 `/analytics/visit` 或 `/analytics/heartbeat` 上报。 | 写作台预览不触发上报。 |
| 配置 `settings` | `GET /settings` 读取站名、简介、网站时区与每页条数。 | `GET /admin/settings` 查看配置，`PUT /admin/settings/{key}` 按键保存。每页条数支持 1–100，站点时区使用有效时区名称。设置页用 `GET /admin/settings/storage-providers` 读取本次部署已启用的存储方式。 |

读者和站主写请求（含注册、登录、上传）须同源，并带 `X-Blog-Request: 1`。非法输入返回 400，未登录返回 401，来源校验失败返回 403，状态冲突返回 409，限频返回 429。文章改为私密、下线或回收后，公开详情、按文章读取评论和发表评论的接口均返回 404。

### 作品展柜和工具口袋

在写作台的「作品」或「工具」中打开条目，既可直接编辑，也可从条目进入 AI 对话。两种方式共用同一套发布规则。

| 可编辑内容 | 字段 |
| --- | --- |
| 两者都有 | 名称、网址标识、发布时间、展示顺序 |
| 作品 | 摘要、Markdown 正文、封面、技术栈、开发阶段、精选排名、源码与演示地址 |
| 工具 | 说明、图标、访问入口、公开或私密 |

草稿可预设过去的时间，留空则使用首次发布的时间。已发布、已下线的条目可以补录时间，再次上线保留原值。编辑器使用北京时间，公开页面按站点时区显示。发布时间独立于展示顺序，不支持预约上线。API 使用带时区的 `publicationTime`，省略或传 `null` 保留现值，传空字符串清除草稿预设。响应中的 `publishedAt` 为实际标注时间，`draftPublishedAt` 为草稿预设。

在对话中可以列出、查看、新建、修改、发布、下线、移入回收站和恢复条目。例如“列出我的所有作品。”、“把作品 #6 的发布时间改为「2025-03-06 15:30:00」。”、“把工具 #3 的展示顺序改为「2」。”。请按实际编号替换。每次写入前会展示拟修改的内容，单独回复「确认修改」才会保存，回复「取消」放弃。预览后若有人改动了记录，需按最新版本重新操作。

番茄专注钟和未来的一封信的目录条目也可编辑。首页按公开目录顺序取前两项。设为私密或下线会隐藏入口，独立工具的访问权限保持不变。

### 文章专栏

在写作台「投递设置 → 所属专栏」里选择已有专栏，或点「新建专栏」创建并自动选中。每篇技术、生活或日记文章可加入一个专栏。默认为「不加入专栏」，独立页面不支持专栏。旧站按顺序补齐 [第 32 号](docs/dev-ops/mysql/sql/32_article_series.sql) 和 [第 33 号](docs/dev-ops/mysql/sql/33_series_management.sql) 迁移。第 32 号为旧文章添加可空的专栏归属，第 33 号保留已有归属并启用管理与排序。

- 站主用 `GET /api/v1/admin/series` 列出自己的全部专栏（包括空专栏），用 `POST /api/v1/admin/series` 提交 `{"name":"实习面试"}`，返回编号和名称。单行名称去除首尾空白后为 1 至 60 个字符，同一站主重名返回 409。
- 创建、保存、自动保存和定时发布用 `seriesId` 写入归属，完整保存时省略或传 `null` 解除归属。只能使用自己的专栏编号。专栏随文章版本一起保存和恢复。公开摘要、正文和写作台文章均返回 `seriesId` 与 `seriesName`。
- `GET /api/v1/series` 只列出有公开、已发布且未回收文章的专栏，按最新文章时间倒序，`articleCount` 为该专栏的公开篇数。访客打开 `/articles?seriesId=9` 可浏览整个专栏，`GET /api/v1/articles?seriesId=9&type=TECH` 可进一步按类型等条件过滤。

在[专栏管理](http://127.0.0.1:5173/admin/series)选择专栏后可修改名称、调整顺序或删除。以下路径均以 `/api/v1/admin/series` 为前缀。

| 操作 | 请求与结果 |
|---|---|
| `GET /{id}` | 返回 `id`、`name`、专栏版本 `version` 及按当前顺序排列的 `articles`，含草稿、私密、定时、已下线和回收站文章。 |
| `PUT /{id}` | 提交 `{"name":"实习面试复盘","version":3}`。名称校验与新建相同，保存后已有文章直接显示新名称。 |
| `PUT /{id}/order` | 提交 `{"articleIds":[42,18,35],"version":4}`，必须包含该专栏全部文章的编号，每篇仅一次。缺少、重复或混入其他文章时返回 400。 |
| `DELETE /{id}?version=5` | 确认后解除全部文章归属并删除专栏，返回 `data: null`。保留正文、网址、发表状态、可见性、定时计划与回收状态。每篇受影响文章的版本递增。恢复历史稿时，已删除的专栏按无归属处理。 |

改名和排序成功后返回最新详情。改名、保存顺序或成员变化会更新专栏版本。写入时使用最新详情中的非负整数版本，版本过期返回 409，请重新读取后再操作。专栏不存在或不属于当前站主时返回 404。

指定 `seriesId` 时先按手动顺序排列再分页。首次排序前按发表时间和文章编号倒序。后来加入或移出再加入的文章排在已排序文章之后，彼此按同一时间规则排列。排序只更新专栏位置和专栏版本，文章的版本和修改时间保持不变。首页和未指定专栏的列表仍按发表时间倒序。

### 文章评论

技术、生活、日记和除「关于我」以外的独立页面默认开启评论。站主可逐篇关闭或重新开启，改类型和重新发布均保留该选择。关闭新评论后仍可阅读已有的公开评论。

评论列表使用 `page` 和 `pageSize` 分页，按评论 ID 倒序排列。所有列表只返回 `PUBLISHED` 的评论。公开列表中，只有当前登录读者自己的评论标记为 `mine=true`。发表成功和本人列表也返回 `mine=true`。访客和站主管理列表中该值始终为 `false`。

公开列表根据读者会话标记本人评论，请从同源页面请求，响应带 `Cache-Control: no-store`。查看本人评论、发表和撤回时可传 `X-Blog-Expected-Author: READER:<读者编号>`。如果其他标签页已切换到不同的读者账号，这些请求会返回 409，避免以错误身份操作。

读者只能撤回本人仍公开的评论，站主只能删除自己文章下仍公开的评论。评论不存在、已撤回、已删除或不属于当前账号的管理范围时，操作返回 404。撤回和删除分别标记为 `WITHDRAWN` 和 `DELETED`，记录从所有评论列表移除。每位读者在最近一分钟内最多发表 5 条，已撤回和已删除的记录也计入额度。站主删除评论的操作记为 `COMMENT_DELETE`，历史 `COMMENT_MODERATE` 操作记录保留。

### 关于我

站主从写作台 `/admin/about` 编辑自我介绍。`GET /api/v1/admin/articles/about` 只读取当前站主的页面，包括草稿、私密、下线和回收站状态。没有本人页面时 `data` 为 `null`。首次用 `POST /api/v1/admin/articles` 创建草稿时指定 `articleType=PAGE` 和 `slug=about`，此后保持这两个字段不变。用 `PUT /api/v1/admin/articles/{id}` 携带最新 `version` 保存，草稿通过 `POST /api/v1/admin/articles/{id}/publish` 发布。回收站中的页面先恢复再编辑。

前台 `/about` 通过 `GET /api/v1/articles/about` 读取公开、已发布且未回收的页面。该页不显示评论区，公开评论和读者本人评论接口始终返回关闭状态及空列表。读者提交新留言或站主尝试开启评论会返回 409。页面不可公开阅读时，访客读取页面和评论均返回 404。

### 相册

站主在 `/admin/albums` 创建相册、选择封面、调整照片顺序和说明。图片先通过 `POST /api/v1/admin/media` 的 `file` 字段上传，每张最多 25 MB。相册可为空，最多 300 张，仅接受本人媒体库已就绪的 JPEG、PNG、WebP 或 GIF。同一张照片在同一相册只能出现一次，未指定封面时使用首张照片。

保存提交完整的 `photos` 列表，更新时在请求体中携带 `version`，删除时用 `?version=…`。版本过期返回 409。`publishPhotoIds` 必须恰好列出本次通过这个相册新增公开的照片编号。新建公开相册或从私密改为公开需确认全部照片，已公开相册只确认新增照片。保存私密相册或没有新增公开照片时传空数组或省略。

访客在 `/albums` 只能浏览公开相册。相册的照片地址单独校验相册可见性和成员关系，原文件 `/media/{id}` 的权限保持不变。照片移出、相册转私密或删除后，对应的相册照片地址返回 404，原文件保留。其他公开相册和已公开的原文件仍可访问。删除原文件前需先解除所有引用，包括私密相册。

### 做个大决定

首页及导航栏的[做个大决定](http://127.0.0.1:5173/decisions)按选定的决定日期倒序排列。同一天内新发布的在前，实际发布时间单独记录。访客可以看决定和留言，读者和站主登录后可以发布、留言、查看自己的决定和撤回自己的内容。站主还可以移除其他人的内容。决定撤回后，其留言也不再公开或接受新留言。决定和留言发布后立即公开。

顺序执行 [09_decision_board.sql](docs/dev-ops/mysql/sql/09_decision_board.sql) 和 [10_decision_photo.sql](docs/dev-ops/mysql/sql/10_decision_photo.sql)。已有决定表只需补 10。配图跟随决定公开和撤回，使用站点默认存储方式，独立于站主的文章媒体库。读者可选图、拖入或粘贴，最多 4 张，每张最多 8 MB，合计最多 16 MB。网页将 JPG、PNG、WebP 转为 JPEG 或 PNG，长边不超过 2400 像素。接口见 [OpenAPI](docs/api/openapi.yaml) 的「做个大决定」。标题最多 80 字，补充说明和留言各最多 1000 字。每个读者每分钟最多发布 5 次决定或留言，两者合计。

业务规则在 `blog-domain` 的 `decision` 领域，持久化适配器在 `blog-infrastructure`，映射文件在 `blog-app`。HTTP 层解析会话并转换为 `blog-api` 的传输对象，客户端不传作者 ID。两个身份同时登录时默认使用读者身份，可在板块内切换。集成测试见 `DecisionBoardHttpIT`。

### 背景音乐

歌单按站主保存在现有的 `site_setting` 表中，键为 `music.playlist.<站主ID>`，首次保存时创建。歌曲保存在媒体库，支持 MP3、M4A、WAV、FLAC、OGG 和 MP4 音轨导入，每个文件最多 25 MB。每份歌单最多 200 首。调整顺序和修改可见性在同一事务中生效，提交旧版歌单返回 409。撤下曲目仅移除歌单引用，保留媒体文件及其访问权限。删除音频前需移除歌单及其他内容中的引用。

MP4 导入及相关集成测试要求运行 Java 的环境能从 `PATH` 调用 `ffmpeg` 和 `ffprobe`，应用镜像已配置安装。通过背景音乐页上传 MP4 时仅保存第一条音轨为私密 M4A，原 AAC 音轨直接复制，其他可解码格式转为 AAC。无音轨时返回 400，不创建媒体。普通媒体上传仍保留视频，已入库的视频可调用 `POST /api/v1/admin/music/extract/{id}` 提取，原件及其权限不变。

### 友情链接

首页通过 `GET /api/v1/friend-links` 读取所有可见友链，只返回名称、网址和简介。按排序值从小到大排列，同值按创建编号排序。第 25 号迁移只建空表。写作台的[友链管理](http://127.0.0.1:5173/admin/friend-links)通过 `/api/v1/admin/friend-links` 管理本人记录。修改时提交完整表单及版本，删除时携带版本参数。隐藏保留原记录。网址需以 HTTP 或 HTTPS 开头，不能包含登录信息。每位站主的同一网址只保存一次。

写作台对话的 AUTO 模式可以列出、添加、修改或删除友链。例如“列出我的友链”“把友链「站名」改为隐藏”“把友链 #3 的排序改为 10”。添加时给出站名和完整网址，可选简介、排序和是否展示。可用原站名、原网址或 #编号 指明目标。同名时需指定一条。友链工具与手工管理共用服务，按当前站主校验归属和版本，实际改动与本轮回复在同一事务中提交。

</details>

<details>
<summary>读者体验 · 搜索、统计、注册、邮件和定时发布</summary>

### 公开文章与搜索展示

文章和独立页面发布后，Node 直接返回含正文、规范网址、页面描述和分享信息的 HTML。文章附带 BlogPosting 结构化数据。搜索标题默认沿用原题，描述优先取摘要，缺省时从正文提取。写作台的「搜索展示（SEO）」可预览、更改标题、描述、封面替代文字，并请求搜索引擎不收录。该选项会从站点地图移除页面，公开链接仍然可访问。保密内容应设为私密或保留在草稿箱。

站主可以从编辑器点「用 AI 优化」，或在「对话」里发送「请检查文章 #42 的 SEO，只给建议」「请优化文章 #42 的 SEO 标题和描述并保存」「把文章 #42 的 SEO 文本恢复自动」。把编号换成实际文章编号。预填后需手动发送。恢复自动文案保留收录选择。写入只修改 SEO 字段，要求文章及 SEO 版本仍然匹配。手工保存使用 `GET / PUT /api/v1/admin/articles/{id}/seo`，冲突时重新读取并核对变更。

从迁移 28 起记录已公开过的地址。修改文章网址后，旧链接永久跳转至当前公开地址。文章转私密或移入回收站后，新旧地址均不可读。上线前设置 `PUBLIC_ORIGIN` 并按[部署说明](docs/dev-ops/DEPLOY.md)验收 [robots.txt](http://127.0.0.1:5173/robots.txt) 和[站点地图](http://127.0.0.1:5173/sitemap.xml)。

### 阅读量、在线人数、累计访客与累计浏览量

首页展示累计访客人次 `siteVisitors`、累计浏览量 `siteViews`、首页浏览 `homeViews` 和全部文章阅读 `articleViews`。累计浏览量始终等于首页浏览与全部文章阅读之和。首页从第 29 号迁移启用时起计算，文章含历史阅读。第 30 号迁移按两项之和校准累计浏览量，移除旧口径中无法归类的差额。

同一浏览器在站点时区 `site_timezone` 的每个自然日内，全站最多记 1 人次，首页最多记 1 次，每篇文章各记 1 次。当天打开首页和两篇不同的文章共增加 1 人次、3 次浏览。目录、相册、独立页面等仅参与访客和在线统计。

公开页面成功显示且可见后向 `/analytics/visit` 上报 `pagePath` 和 `pageViewId`。同一次打开的网络重试沿用原编号，服务端保留 24 小时回执，防止跨日重试重计。心跳只更新在线，清理过期凭据不改变累计值。

`site_visitor` 为匿名浏览器摘要和最近计入访客人次的 UTC 时间，旧访客在迁移日不再重复登记。访客人次由 `site_visitor_total` 累加。清除浏览器数据、使用独立隐私窗口或换设备后可能被视为新访客。

公开的技术、生活或日记文章按稳定的文章 ID 去重。单篇阅读、全站文章阅读和累计浏览在同一事务中增加。改网址不重复计数，转私密、下线或进入回收站后，公开统计接口返回 404。

可见的前台页面每 30 秒发送一次心跳。本文和全站在线分别统计最近 90 秒内活跃的不同浏览器，访客无需登录。独立页面、首页和目录参与全站在线。不同设备或浏览器会分别计数。浏览器禁止本站存储时，页面仍可读取统计快照。站主与读者的账号页、后台、单独读取详情 API 都不会产生浏览记录。

统计写请求使用同源 `X-Blog-Request: 1`。浏览器持有随机 UUID，服务端保存其摘要，短期去重和在线记录到期后定期清理。累计数独立存放，文章内容的修改时间和版本号不受影响。

### 读者注册与发信

读者从前端 `/reader` 注册和登录。注册和重设密码使用 6 位随机数字验证码，保留前导零。通过 SMTP 投递，15 分钟内有效，重发替换旧码。服务端使用加盐慢哈希保存验证码，原 22 位验证码需重新获取。发件人名称为「春日部邮局」，若找不到可检查垃圾邮件。重置密码或停用账号会撤销已有读者会话。

发信配置可以写入本机已忽略的 `config/application-dev.properties`，或由部署环境注入。下例用于要求 STARTTLS 的 SMTP 服务，服务器、端口、账号、授权码和获准的发件地址须替换成服务商给出的值。

```properties
spring.mail.host=smtp.example.com
spring.mail.port=587
spring.mail.username=your-mailbox@example.com
spring.mail.password=<邮箱服务商发放的 SMTP 凭据>
spring.mail.properties.mail.smtp.auth=true
spring.mail.properties.mail.smtp.starttls.enable=true
spring.mail.properties.mail.smtp.starttls.required=true
personal-site.reader.mail-from=your-mailbox@example.com
```

未配置可投递的 SMTP 时，需要立即发信的验证码请求会返回 503。对外部署使用 HTTPS，并在 TLS 终止代理之后设置 `PERSONAL_SITE_READER_SECURE_COOKIE=true`。应用默认仅信任回环代理提供的客户端地址。当前独立前端按 TCP 客户端地址重建转发头。部署为其他拓扑时应让入口代理清理外部转发头，并在 Tomcat 中配置实际受信任的代理地址。

### 未来的一封信

在 [未来的一封信](http://127.0.0.1:5173/tools/future-letter) 登录读者账号，按设备本地时间选择投递时间。信只寄到本人已验证的邮箱，收件地址由服务端从读者账号读取。写请求需要同源及 `X-Blog-Request: 1`。

- `POST /api/v1/reader/future-letters` 接收 `requestId`（UUID）、单行标题 `subject`（1–80 字）、正文 `body`（1–5000 字）和投递时间 `deliverAt`（ISO 8601 UTC 时间）。首次提交时须至少提前 1 分钟，最远可选 10 年后。
- 每封新信生成一个 UUID。网络超时后用相同标识和原内容重试，会返回原信件的当前摘要。同一读者用相同标识更改内容、时间或重发已撤销的信会收到 409。
- 四个信件接口都支持可选请求头 `X-Blog-Expected-Author: READER:<读者编号>`。使用打开信箱时的读者编号，能在其他标签页切换账号后阻止误投、误撤销或读取其他信箱。与当前登录身份不一致时返回 409。
- `GET /api/v1/reader/future-letters?page=1&pageSize=10` 返回 `{items, total}`，每页 1–50 封。创建回执和列表只含编号、标题、时间与投递状态。到期后本人通过 `GET /api/v1/reader/future-letters/{id}` 查看正文，即使邮件投递失败也可在站内拆信。提前拆信返回 409。
- `DELETE /api/v1/reader/future-letters/{id}` 可撤销尚未到期的待投递信件，成功返回 200，同时清空标题和正文，保留请求标识以防重发。已到期返回 409，其他读者的信、已撤销或不存在的信返回 404。

定时信复用验证码的 SMTP 配置和发件地址 `personal-site.reader.mail-from`。后端默认启用投递任务（`blog.future-letters.enabled=true`），每 2 秒检查一次到期信件（`blog.future-letters.poll-ms=2000`）。关闭浏览器后任务仍可运行。设为 `false` 只暂停后台发信，读者仍可预约和到期拆信。

预约成功时状态为 `PENDING`，投递时为 `SENDING`。后端投递前再次核对账号，已停用的账号不会发信。SMTP 发送失败时依次等待 1、5、30 分钟重试，再次失败则标记为 `FAILED`。已寄出 `SENT` 表示发信服务接受了邮件，实际收件还取决于收件服务。

### 文章发布时间

`GET /api/v1/articles?publishedDate=2024-02-29` 查询当天公开发表的文章。日期对应 `publishedAt`，与记录日期 `contentDate` 相互独立。按站点配置 `site_timezone`（默认 `Asia/Shanghai`）计算当天零点到次日零点，含起点、不含终点。使用四位年份的 `YYYY-MM-DD`，年份 1000–9999。省略该参数可查询全部日期，空串、格式错误或不存在的日期返回 400。可与类型、标签、关键词和分页组合使用，`total` 统计符合全部条件的文章数。

在写作台编辑文章，打开「投递设置」修改「发布时间」。按北京时间填写，精确到秒。选过去或当前时间再保存可以调整发表日期及列表顺序。「记录日期」独立保存，用于标记事情发生的那天。

草稿留空时取点击发布的时间。选未来时间后点「定时发布」，修改已预约的文章或时间后点「更新定时」。预约期间不自动提交修改。已发表的文章需先确认下线。点「取消定时」后文章仍为草稿或下线状态。移入回收站也会取消预约，恢复时不再预约。私密文章到期仍为私密。

关掉写作台不影响定时发布。后端默认每秒扫描一次数据库，服务停机期间的预约会在恢复后补发，保留原定发布时间。到期后重新核对版本和配图权限，只公开作者确认过的文件。若权限发生变化导致定时失败，请在编辑页重新核对并设置未来时间。

接口字段 `publicationTime` 要带时区偏移，普通保存省略时保留原值。草稿的回填时间由管理端的 `draftPublishedAt` 返回。预约使用独立的 `scheduledAt`，到期后写入正式 `publishedAt`。各接口见 [OpenAPI](docs/api/openapi.yaml)。

### 创作足迹

博客首页通过 `GET /api/v1/activity` 展示北京时间含今天在内的近 30 天。接口无需登录，按日期升序返回 `days`，无操作的日期补零。`total` 是操作总次数，`activeDays` 是有记录的天数。统计覆盖所有启用站主的创作记录，含私密内容的操作次数，排除未来记录。访客看不到站主身份、操作类型、具体时刻、资源编号或内容。

工作台在最近编辑的草稿下展示当前站主的创作足迹。`GET /api/v1/admin/activity` 默认按北京时间统计含今天在内的近 365 天，传入 `?year=2026` 可按自然年查看。点击日期可查看各项操作次数。接口仅返回按日期和动作汇总的计数。

成功的变更和足迹在同一事务提交。首次升级只从已有的创建时间、保存的文章版本等可核对的时间记录回填。历史文章的标注发布日期单独归类，无法还原的编辑没有计入。请在停止写入时执行第 15 号迁移一次。

</details>

<details>
<summary>AI 写作台 · 对话、附件、按需加载工具、专栏和相册</summary>

### 写作台对话

站主登录后，点击“工作台”下方的“对话”（`/admin/ai`）。直接输入即可开始聊天，也可以从最近对话中接着聊。按 Enter 发送，Shift + Enter 换行。“对话”支持查询本站文章和作品，包括本站主的草稿、私密和已回收内容。消息、附件引用和发布结果保存在 MySQL，按站主和会话隔离。最近的消息随请求发送，需要更早内容时，模型可以向前翻阅当前会话。

“最近对话”按本地日期分组，支持搜索标题。可点击记录右侧的垃圾桶，或打开记录后点击“删除对话”。确认后，`DELETE /api/v1/admin/ai/conversations/{id}` 在同一事务内删除会话、任务、消息和已绑定的私有文件。历史无法恢复，已发布文章和媒体库图片保留。只允许站主删除自己的记录，已有任务排队或生成时返回 409。删除时保留首条请求编号的哈希，防止旧页面重复发起发布。每位站主最多保留一条模型偏好，无消息正文。已升级至决定配图的数据库需先执行 11 至 14 号迁移。

在同一个输入框中说清要求即可。比如先发“把这段整理成一篇技术草稿”，接着说“把刚才那篇公开发布”，再说“把标题改成《例行检查》，其余不动”。新请求使用 `AUTO`，无需选择文章类型。模型先判断意图，再按需调用查询、写入或追问工具。讨论和建议保持只读，创作未要求公开时默认保存为私密草稿。明确要求发布时可直接公开新稿或已有草稿。正文改稿每次只处理一篇文章。

### 对话管理相册

在[相册管理](http://127.0.0.1:5173/admin/albums)点“用 AI 管理”，或在对话里发送“列出我的相册”“新建私密相册「四季」，加入本轮所有附图”“把媒体库的照片 #8 加入相册 #3”。同名相册请用编号。相册编号、媒体编号和文章编号各自独立。

可以改名称、简介、可见性，管理成员、封面和单张说明，移动一张或给出所有照片的目标顺序。新建默认私密。公开相册、向公开相册添加照片时，先核对将公开的照片编号，再单独回复“确认公开”。删除相册需回复“确认删除”。两者都可回复“取消”。确认仅限原会话紧接提示的纯文字回复。相册已变化时需要重新核对。删除相册、移出照片均保留媒体库文件及其独立权限。

### 工具注册与按需加载

[StudioToolRegistry](blog-infrastructure/src/main/java/daoha/top/infrastructure/adapter/port/StudioToolRegistry.java) 在初始化时检查重名及领域写操作映射。每次消息创建独立的工具范围。识别阶段只接收当前消息、附件数量、有限历史和会话指代。按业务范围预选工具，未匹配到操作时只预加载相应目录查询。其余管理工具可经 `load_tools` 发现一次，再通过新请求核对完整定义及参数。

生成阶段的 `resources` 只允许预选本地只读查询。普通闲聊仅有 `load_tools`，需更多资料时逐组申请，实际数据通过查询工具取得。附加查询工具只在下一次模型请求可用。写入由领域动作限定，联网单独校验当前消息中的公开关键词。旧 `CHAT` 只额外允许按需准备待确认的改稿，旧 `PUBLISH` 保留稿件格式化工具。

- 新增只读能力时在 [StudioReadTools](blog-infrastructure/src/main/java/daoha/top/infrastructure/adapter/port/StudioReadTools.java) 注册类别、参数和处理函数。类别自动进入发现目录。数据访问经过当前站主与会话绑定的 `StudioAiModel.Tools`。
- 新增文章操作时在 [StudioWritingTools](blog-infrastructure/src/main/java/daoha/top/infrastructure/adapter/port/StudioWritingTools.java) 注册定义，在 [StudioAgent.Action](blog-domain/src/main/java/daoha/top/domain/studioai/StudioAgent.java) 声明授权关系，并实现领域校验和事务。
- 新增独立管理能力时在 [StudioManagementTools](blog-infrastructure/src/main/java/daoha/top/infrastructure/adapter/port/StudioManagementTools.java) 声明适用范围、参数、预选提示和决策类型。在 [StudioAgentService](blog-domain/src/main/java/daoha/top/domain/studioai/StudioAgentService.java) 分派领域服务。预选提示只减少发送的定义，不能授予操作权限。服务端仍须核对站主原话、归属、版本及任务租约。
- 用 `StudioToolRegistryTest`、`StudioAlbumsIT` 检验范围隔离、旧接口、公开确认和文件保留。隔离环境可通过 JVM 选项 `-Dblog.ai.traceTools=true` 记录协议转换后的工具名及模型选择。默认关闭，不记录对话、回复、参数或密钥。

### 对话管理专栏

如果已完成第 33 号迁移，AI 专栏管理无需新增表。可以从“专栏管理 → 用 AI 管理”选一条可编辑的提示，或在普通对话中直接发消息。示例中的编号需要替换为本人文章或专栏的编号。

| 需求 | 示例消息 |
|---|---|
| 查询和分析 | 列出我的专栏。查看专栏「实习面试」的文章和顺序。 |
| 新建与整理 | 新建专栏「实习面试」，并把文章 #8、#12 加入该专栏。 |
| 写作 | 在「实习面试」专栏里写一篇关于简历准备的私密草稿。 |
| 移动与改名 | 把这个专栏里的文章 #12 移到第一位。把这个专栏改名为「求职记录」。 |
| 全量排序 | 把专栏「求职记录」按 #12、#8 的顺序排列。 |
| 解除归属 | 把文章 #8 从专栏「求职记录」移出。 |
| 删除专栏 | 删除专栏「求职记录」。核对助手给出的名称和文章数，单独回复“确认删除”或“取消”。 |

查询可读本人全部专栏，访客端仍然只显示公开文章。指定文章时可用完整标题或 #编号。同名时用编号。仅变更归属支持一次选择多篇，转入新专栏会解除原归属。指定全量顺序时包括未公开和回收站文章。过期版本、错误归属或重复编号会阻止写入。删除确认只接受同一会话紧接着提示的纯文字回复，清空归属并保留全部文章。专栏变更和该轮回复共同提交，授权依据限于站主输入及可核实的会话指代。

改原文支持正文、标题、摘要、标签、类型、可见性、记录日期、发布日期、插图和恢复历史版本。重名、关键要求缺失或涉及未授权的私密文件时，助手会暂停并在当前会话中询问。直接回复编号或补充要求即可。文章归属、版本、媒体权限及任务租约由服务端校验，写入和对话结果在同一事务完成。旧版 `CHAT` 和 `PUBLISH` 请求沿用原语义，旧待审消息仍可核对或放弃。

已保存的改动沿用文章原网址。每次明确修改之前保存快照，自动保存草稿不逐次留档。可直接要求“列出刚才那篇的历史版本”和“恢复到版本 2”。恢复后版本号继续增加，可见性保持当前设置。历史记录不备份媒体文件本身。恢复时会重新检查文章引用的媒体文件。

可直接说“请联网查一下 Java 虚拟线程，附上来源链接”。模型从本条消息提取公开检索词，服务端限制为用户原文中的连续片段，最多 100 个字符。也兼容首行 `/联网 关键词`。不要把私人信息写入检索词。只读取结果摘要和链接，图片请从来源页核对许可后再使用。网页使用 Bing RSS 和中文维基百科，图片来源为 Wikimedia Commons，相关接口见 [MediaWiki 搜索说明](https://www.mediawiki.org/wiki/API:Search)。若运行环境需要 HTTP 代理，可设置 `personal-site.ai.search-proxy`，只影响搜索请求。

文件可以从电脑直接拖进对话窗口，也可以用输入框旁的加号选择。图片和普通文件每条消息合计最多四个，总大小不超过 12 MiB。发送前可以移除附件，发送后可以从历史消息下载原文件。普通文件始终私有。要求公开发布时，文件中的资料可能被写进公开正文。助手会将本轮所选图片发给模型看图，也可以只用文字发布。发布成功后会给出访客文章链接，所选图片随文章公开。模型能读取 UTF-8 文本和 DOCX 正文。已安装 pdftotext 时还可读取 PDF 前 24 页的文字层，扫描件不做 OCR。其他二进制文件保留原件供下载。历史附件可以重新选入同一对话，网络中断后可以重试原消息。未发送的普通文件暂存 7 天。

发送后，写作台会显示是否已受理。受理后，即使离开页面或关闭浏览器，正在运行的博客后端仍会继续处理。回来打开同一对话即可看进度、文章链接或失败原因。网络中断后先核对状态，失败任务只有在站主手动重试时才会再次执行。处理期间后端进程中断时，已开始且结果不确定的任务超时后允许手动重试，不会自动重复投递。

配图在送给模型识别时会按需缩小，以减少网关等待时间。媒体库和访客文章仍使用上传的原图。自动任务先识别意图，再生成答复或调用工具。若网关或所选模型仍未完成，回到对话可以查看失败提示并决定是否重试。

在「写作台 → 对话 → 模型设置」填写服务地址、协议和 API Key。支持 OpenAI 兼容 Chat Completions、Anthropic Messages 和 Ollama 原生 Chat。可以填服务根地址、带前缀的 API 基址或完整对话地址。根地址分别补全 `/v1/chat/completions`、`/v1/messages` 和 `/api/chat`。公网服务使用 HTTPS，本机和私网 IP 也可使用 HTTP。地址不接受用户信息、查询参数或锚点，网关重定向会被拒绝。

「获取模型」向当前表单地址请求目录，只显示实际返回的模型 ID，支持搜索。如果服务不提供目录，可直接输入 ID。「测试连接」向所选模型发送一条要求回复 OK 的短消息，显示耗时，可能产生少量费用。测试不携带会话、文章或工具，也不保存设置。目录中的模型未必支持聊天、看图或工具调用。

点击「保存设置」后当前站主的后续对话立即使用新设置。正在排队或生成时，请等本轮结束再保存。默认跟随上次成功回复的模型，模型已下架时回退到默认模型。改选默认模型会切换到固定模式，可再次勾选跟随。顶部模型选择器仍可临时指定本条消息使用的模型。重试保留原请求的模型 ID。

首次保存前使用服务配置 `personal-site.ai.endpoint`、`personal-site.ai.model` 和 `personal-site.ai.api-key`（或 `PERSONAL_SITE_AI_API_KEY`），默认连接 `http://127.0.0.1:8899/v1/chat/completions`，默认模型为 `gpt-4o`。页面不返回密钥原文。同一地址和协议下留空沿用密钥，更换地址或协议需重新填写，勾选「使用无密钥连接」后保存会清除该站主的已保存密钥。正常对话可能将历史、所选图片和工具读取的资料发给新服务，请只配置可信网关。

数据库迁移到 18 后，每位站主独立保存网关配置。API Key 由 AES-GCM 加密，主密钥独立保存。单机首次保存非空密钥时自动生成工作目录下的 `data/private/studio-gateway.key`，请保持工作目录一致、持久挂载并单独备份该文件。多实例应在首次保存前统一设置 `PERSONAL_SITE_AI_MASTER_KEY`（32 字节随机密钥的标准 Base64 编码）。切换启动方式时需沿用相同主密钥，丢失将无法解密已保存的 API Key。

</details>

<details>
<summary>前端接入 · 同源代理、请求封装和编辑器示例</summary>

### 前端接入

本地默认后端地址为 `http://127.0.0.1:8091`。浏览器使用相对 URL。若开发服务器另开端口，把 `/api` 和 `/media` 都代理至后端，保持浏览器的 Origin 与后端识别的请求协议、Host、端口一致。打开写作台先调 `GET /api/v1/admin/session`，收到 401 就显示登录页。登录成功后由浏览器自动携带 HttpOnly 会话 Cookie。

| 界面 | 调用顺序与字段 |
|---|---|
| 首页与文章列表 | 先读 `GET /api/v1/settings`。接口分页默认 `page=1&size=20`，跟随站点设置时显式传 `size=page_size`。文章按 `type`、`seriesId`、`tag`、`keyword`、`publishedDate` 筛选。 |
| 文章详情与关于我 | 用列表的 `slug` 取公开详情，渲染 `bodyMarkdown`。默认列表省略独立页，关于我用 `GET /api/v1/articles/about`。Markdown 渲染关闭原始 HTML。 |
| 作品与工具 | 作品详情取 `/api/v1/projects/{slug}`。工具详情取 `/api/v1/tools/{slug}`，“进入工具”按钮使用响应中的 `entryUrl`。作品和工具的管理端都用数字 `id`。 |
| 媒体选择器 | 用 `FormData` 的 `file` 字段上传，单文件上限 25 MB，由浏览器生成 multipart 的 Content-Type。取返回的 `id` 填入 `coverMediaId` 或 `iconMediaId`，正文插入 `![说明](/media/{id})`。文件默认私密，需要公开原文件地址时先改媒体可见性。 |
| 公开相册 | 从列表的 `coverMediaId` 或详情 `photos` 的 `mediaId` 取图片编号，通过 `/api/v1/albums/{id}/photos/{mediaId}` 读取。空相册的封面编号为 `null`。 |
| 站点设置 | 同时读取 `/api/v1/admin/settings` 和 `/api/v1/admin/settings/storage-providers` 生成表单。保存每页条数发送 `{"value":12}`；时区等文本键发送字符串。 |

下面的请求函数适用于 JSON 业务接口。媒体库的原文件地址为 `/media/{id}`，相册照片使用上表的专属地址。

```js
async function api(path, { method = 'GET', body } = {}) {
  const headers = { Accept: 'application/json' };
  const multipart = body instanceof FormData;
  if (method !== 'GET' && method !== 'HEAD') headers['X-Blog-Request'] = '1';
  if (body !== undefined && !multipart) headers['Content-Type'] = 'application/json';

  const response = await fetch('/api/v1' + path, {
    method, headers, credentials: 'same-origin',
    body: body === undefined || multipart ? body : JSON.stringify(body)
  });
  const result = await response.json().catch(() => null);
  if (!response.ok || result?.code !== '0000') {
    throw Object.assign(new Error(result?.info || `请求失败（HTTP ${response.status}）`),
      { status: response.status, code: result?.code });
  }
  return result.data;
}
```

**文章编辑器示例。** 以下操作由对应的用户动作触发。输入时仅对草稿执行自动保存；点击发布时，先等待当前保存结束，再用服务端返回的版本发布。

```js
// 登录表单提交。username、password 来自用户输入。
await api('/admin/session', { method: 'POST', body: { username, password } });

// 首次保存新稿。后端会分配 id、slug 和 version。
let article = await api('/admin/articles', { method: 'POST', body: {} });
const editable = {
  slug: article.slug, articleType: 'TECH', title: '我的第一篇文章',
  summary: null, bodyMarkdown: '## 开始写作',
  coverMediaId: null, tags: [], visibility: 'PUBLIC', contentDate: null, featuredRank: null
};
article = await api(`/admin/articles/${article.id}/autosave`, {
  method: 'PUT', body: { ...editable, version: article.version }
});
article = await api(`/admin/articles/${article.id}/publish`, {
  method: 'POST', body: { version: article.version }
});
```

编辑已有文章、作品或工具时，用管理详情回填**全部可编辑字段**。普通保存与文章自动保存都提交完整表单，省略字段可能清空旧值或恢复默认值。已发布文章点“保存修改”时调用 `PUT /admin/articles/{id}`。作品发布后可见；文章和工具还要满足 `visibility=PUBLIC`。回收后从 `inTrash=true` 列表读取，恢复时提交该记录的最新版本。

| 响应 | 界面处理 |
|---|---|
| 400 / `0002` | 显示 `info` 并保留表单。公开发布引用私密媒体或未启用存储的文件时，修正引用后可继续提交。 |
| 401 / `0401`，403 / `0403` | 401 引导登录；403 检查同源代理和写请求头。 |
| 404 / `0404` | 访客显示“内容暂不可见”，覆盖隐藏内容与不存在两种情况。 |
| 409 / `0409` | 编辑版本或状态冲突时保留输入，重读管理详情后核对修改。名称重复、媒体仍被引用也返回 409，按当前操作展示 `info`。 |
| 413 / `0413` | 提示重新选择 25 MB 以内的文件。 |

</details>

<details>
<summary>后端设计 · 写作与媒体的一致性、DDD 模块和扩展方式</summary>

## 写作与媒体的一致性

- **草稿与发布。** 编辑器可以自动保存草稿，已发布文章由站主明确保存修改。写入携带读取到的 `version`，条件更新同时核对身份、状态与版本。发布操作针对已保存版本，沿用已有的发布时间或草稿预设，两者均为空时取当前时间。`PUBLISHED + PRIVATE` 可用于定稿的私密日记。软删除保留原状态与 slug，恢复时重新检查访问条件。
- **公开引用。** 内容写入事务按媒体 ID 升序锁行，核对归属、就绪状态以及公开展示所需的媒体可见性。检查范围包括封面或图标以及 Markdown 中的 `/media/数字`。正文引用采用保守文本匹配，文档示例代码中的同型路径也可能被识别为引用。回收站的正文和封面同样保护媒体免于删除。
- **文件生命周期。** 当前文件存储适配器为 `LOCAL`，单文件上限 25 MB。上传后默认私密。改为私密后访客无法通过 `/media/{id}` 读取该文件，公开相册的照片地址独立授权。识别为支持的图片或 MP4 时可内联查看，其他文件以附件下载。删除分阶段标记并在行锁内复核引用，文件操作失败后可重试。数据库记录和原始文件分开保存，备份时需同时保留数据库及上传目录。

## DDD 代码放置与依赖

沿用 `group-buy-me` 的接口与实现分层。Java 根包为 `daoha.top`。

| Maven 模块 | 文件位置 | 职责 |
|---|---|---|
| `blog-api` | [api](blog-api/src/main/java/daoha/top/api)、`api/dto`、`api/response` | 定义外部调用契约、请求与响应。 |
| `blog-trigger` | [trigger/http](blog-trigger/src/main/java/daoha/top/trigger/http) | Controller 实现 API 接口，绑定 HTTP 路由，取得可信登录身份，转换响应。 |
| `blog-domain` | [domain](blog-domain/src/main/java/daoha/top/domain) 下各业务的 `service`、`model`、`adapter/repository`、`adapter/port` | 维护业务规则和事务，定义所需仓储与外部能力。 |
| `blog-infrastructure` | [adapter/repository](blog-infrastructure/src/main/java/daoha/top/infrastructure/adapter/repository)、[dao](blog-infrastructure/src/main/java/daoha/top/infrastructure/dao)、[dao/po](blog-infrastructure/src/main/java/daoha/top/infrastructure/dao/po)、`adapter/port` | 仓储实现调用 DAO，转换 PO 与领域模型；存储和密码哈希由适配器实现。 |
| `blog-app` | 启动类、[Mapper XML](blog-app/src/main/resources/mybatis/mapper)、环境配置及集成测试 | 装配 HTTP 服务、存储和数据库访问模块。 |
| `blog-types` | `types/enums`、`types/exception`、`types/model` | 提供共享响应码、业务异常和分页结果。 |

本工程内，`app → trigger + infrastructure`，`trigger → api + domain + types`，`infrastructure → domain`，`domain → types`，`api` 为独立契约模块。

以公开文章详情为例，[IPublicArticleService](blog-api/src/main/java/daoha/top/api/IPublicArticleService.java) 定义对外方法，[PublicArticleController](blog-trigger/src/main/java/daoha/top/trigger/http/PublicArticleController.java) 实现该契约。[ArticleQueryService](blog-domain/src/main/java/daoha/top/domain/content/service/query/ArticleQueryService.java) 通过领域内的 [IArticleRepository](blog-domain/src/main/java/daoha/top/domain/content/adapter/repository/IArticleRepository.java) 查询；运行时注入 [ArticleRepository](blog-infrastructure/src/main/java/daoha/top/infrastructure/adapter/repository/ArticleRepository.java)，由它调用 [IArticleDao](blog-infrastructure/src/main/java/daoha/top/infrastructure/dao/IArticleDao.java) 及[文章 Mapper XML](blog-app/src/main/resources/mybatis/mapper/article_mapper.xml)。数据库 JSON 和 UTC 时间的转换集中在仓储实现。更换数据库时，应同时核对约束、行锁与时间语义。

### 如何扩展发布与存储

[PublicationRuleFactory](blog-domain/src/main/java/daoha/top/domain/publication/service/factory/PublicationRuleFactory.java) 负责装配文章、作品和工具的发布规则。三个领域模型分别定义自己的发布条件，例如文章需要标题、工具需要可访问的入口。发布时先检查必填项，再检查引用的媒体。新增三类内容共用的发布要求时，在工厂的发布分支加入规则；仅针对工具的要求放在工具模型内。下表中的动作针对已保存的版本。

| 动作 | 进入仓储条件更新之前 |
|---|---|
| 发布、恢复已发布内容 | 验证原状态允许此次动作，检查发布必填项及媒体。向访客公开时，引用的媒体也须公开，并且所在的存储方式已经启用。 |
| 恢复草稿或已下线内容 | 验证记录在回收站，复核媒体归属和就绪状态，允许保留草稿中的私密引用。 |
| 下线、移入回收站 | 验证状态转换。即使先前引用的文件已失效，站主仍能撤下内容。 |

存储方式通过 [IFileStore](blog-domain/src/main/java/daoha/top/domain/media/adapter/port/IFileStore.java) 扩展。接入 COS 等库表已支持的存储类型时，在基础设施层提供实现，声明存储代码、展示名、分配新位置和读写删除行为，并在配置就绪时启用。应用启动时将实现交给 [FileStoreFactory](blog-domain/src/main/java/daoha/top/domain/media/service/factory/FileStoreFactory.java)，同一代码重复注册会导致启动失败。设置页和配置校验从工厂读取同一清单。切换默认方式只影响新上传，已有文件按每行记录的存储类型、桶和对象键读取或删除。

现有数据库允许 `LOCAL`、`COS` 和 `ALIYUN_OSS`。增加其他存储代码时，需要一并迁移 MySQL 中的 `validate_media_asset` 校验。

</details>

<details>
<summary>回归验证 · 独立测试库与集成测试命令</summary>

## 回归验证

在独立 MySQL 测试库依次执行基础七表和第 02 至 35 号迁移。若与开发库位于同一实例，准备测试副本时把建库语句和基础脚本的 `USE` 指向测试库，在同一测试库运行后续迁移，然后将 `SPRING_DATASOURCE_URL` 指向该库。请用未创建过 `about` 的测试库验证「关于我」，已有该页时 `DiscussionHttpIT` 会跳过这条用例以保留原文。设置数据库凭据以及 `BLOG_TEST_INBOX_PYTHON`（Python 3.8–3.11 可执行文件路径）后运行。读者集成测试会打开临时回环 SMTP 端口，将真实邮件投递到本次测试的临时收件目录。

`ArticleSeriesHttpIT` 覆盖专栏创建、归属、公开范围、组合检索、自动保存、定时变更和历史还原。`ArticleSeriesManagementHttpIT` 覆盖改名、归属和版本校验、排序分页及删除专栏时的文章保留。`PublicArticleHttpIT` 覆盖站点日期边界、组合筛选和分页。`FutureLetterHttpIT` 通过真实读者会话和 MySQL 检查权限、幂等、撤销和到期拆信。该测试关闭后台投递任务，不验证对外邮件送达。

```powershell
mvn -pl blog-app -am "-Dtest=*IT" "-Dsurefire.failIfNoSpecifiedTests=false" test
```

[DAO 集成测试](blog-app/src/test/java/daoha/top/test/dao)验证 MySQL 约束、查询条件及版本更新。[HTTP 集成测试](blog-app/src/test/java/daoha/top/test/http)启动真实服务端口，覆盖登录、写作、类型与标签筛选、可见性、回收恢复、媒体上传与下载、展示及配置。报告由 Maven 写入 `blog-app/target/surefire-reports/`。

</details>



