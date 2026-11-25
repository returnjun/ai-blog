# 个人网站

一个 Java 17 / Spring Boot 模块化单体。访客可以阅读文章、查看作品与工具目录；站主在同一网站的写作台编辑内容、管理媒体与配置。前端直接调用同源 HTTP 接口，MyBatis 连接 MySQL，正文在浏览器中使用随应用打包的 markdown-it 渲染。页面入口见[公开网站](blog-app/src/main/resources/static/index.html)和[写作台](blog-app/src/main/resources/static/admin/index.html)。

## 本地启动

需要 JDK 17、Maven（推荐 3.9.x）和可连接的 MySQL。开发配置使用 `127.0.0.1:3306/personal_site`；初始化方案在 MySQL 8.0.13 上验证。首次建新库时按顺序执行[建库脚本](docs/dev-ops/mysql/sql/00_create_personal_site.sql)与[七表初始化脚本](docs/dev-ops/mysql/sql/personal_site_v1_7_tables.sql)。已有本项目库可直接启动。初始化脚本写入五项站点配置，同名对象会报错。

Windows 下在项目根目录运行[启动脚本](start-local.ps1)。第一次创建站主账号时使用：

```powershell
.\start-local.ps1 -BootstrapAdmin
```

脚本会在缺少配置时提示输入数据库密码及首次建号凭据，密码输入隐藏。首次建号只在管理员表为空时进行，登录名统一为小写，密码至少 12 个字符且 UTF-8 长度最多 72 字节。后续运行 `.\start-local.ps1`，打开[网站首页](http://127.0.0.1:8091/)或[写作台](http://127.0.0.1:8091/admin/)。用 `-Port` 切换本次监听端口，按 Ctrl+C 停止前台运行的服务。

| 环境变量 | 用途 |
|---|---|
| `PERSONAL_SITE_DB_PASSWORD` | MySQL 连接密码。数据库账号与 JDBC 地址可通过 `SPRING_DATASOURCE_USERNAME`、`SPRING_DATASOURCE_URL` 覆盖。 |
| `PERSONAL_SITE_ADMIN_USERNAME`、`PERSONAL_SITE_ADMIN_PASSWORD` | 首次初始化站主的登录名和密码；可由启动脚本询问。首次建号完成后，日常启动只需要数据库凭据。 |
| `PERSONAL_SITE_UPLOAD_DIR` | 本机媒体目录，对应配置项 `personal-site.upload-dir`。默认使用启动工作目录下的 `data/uploads`。 |

## 页面与接口

公开页面有 `/`、`/articles`、`/articles/{slug}`、`/projects`、`/projects/{slug}`、`/tools`、`/catalog/tools/{slug}` 和 `/about`。“关于我”读取 slug 为 `about` 的公开独立页面。工具目录详情中的访问入口可以指向独立工具。Markdown 正文支持本地媒体地址 `/media/{id}`，浏览器渲染时关闭原始 HTML。

以下业务接口以 `/api/v1` 为前缀，文件字节独立从 `/media/{id}` 读取。JSON 响应使用 `{code, info, data}`；分页数据使用 `{items, total}`，分类列表直接返回数组。

| 模块 | 公开入口 | 写作台入口与操作 |
|---|---|---|
| 内容 `content` | `GET /articles` 支持类型、分类、精确标签、关键词和分页，只读取摘要列；`GET /articles/{slug}` 返回正文。 `GET /categories` 返回含公开分区文章的分类。 | `/admin/articles` 创建草稿、分页；`/{id}` 查看、保存；`PUT /{id}/autosave` 自动保存草稿；`POST /{id}/{publish\|offline\|trash\|restore}` 变更状态。`/admin/categories` 列出、添加分类，`/{id}` 支持改名、排序与删除。 |
| 展示 `showcase` | `GET /projects`、`GET /tools` 及各自的 `/{slug}` 详情。作品可按开发阶段、技术栈筛选。 | `/admin/projects`、`/admin/tools` 支持草稿、修改、上下线、回收和恢复。项目阶段与发布状态独立；工具目录另有公开或私密属性。 |
| 媒体 `media` | `GET /media/{id}` 返回已就绪的公开文件；登录的所有者也可读取自己的已就绪私密文件。 | `GET /admin/media` 分页，`POST /admin/media` 用 multipart 的 `file` 字段上传；`PUT /admin/media/{id}/visibility` 改可见性，`DELETE /admin/media/{id}` 删除。 |
| 身份 `identity` | 访客公开阅读无需登录。 | `POST /admin/session` 登录，`GET /admin/session` 查询当前身份，`DELETE /admin/session` 退出。会话使用服务端签发的 HttpOnly Cookie；后台请求核对账号启用状态和会话版本。 |
| 配置 `settings` | `GET /settings` 读取站名、简介、网站时区与每页条数。 | `GET /admin/settings` 查看配置；`PUT /admin/settings/{key}` 按键校验并保存。每页条数支持 1–100，站点时区使用有效时区名称。 |

管理端写请求（含登录与上传）须同源，并带 `X-Blog-Request: 1`。写作台自动附上。非法输入返回 400，未登录管理请求返回 401，未通过来源校验的请求返回 403，版本冲突返回 409。私密、草稿、下线、回收站和缺失的文章在公开详情接口统一返回 404。

## 写作与媒体的一致性

- **草稿与发布。** 编辑器可以自动保存草稿，已发布文章由站主明确保存修改。写入携带读取到的 `version`，条件更新同时核对身份、状态与版本。发布操作针对已保存版本，保留首次发布时间。`PUBLISHED + PRIVATE` 可用于定稿的私密日记。软删除保留原状态与 slug，恢复时重新检查访问条件。
- **公开引用。** 内容写入事务按媒体 ID 升序锁行，核对归属、就绪状态以及公开展示所需的媒体可见性。检查范围包括封面或图标以及 Markdown 中的 `/media/数字`。正文引用采用保守文本匹配，文档示例代码中的同型路径也可能被识别为引用。回收站的正文和封面同样保护媒体免于删除。
- **文件生命周期。** 当前文件存储适配器为 `LOCAL`，单文件上限 25 MB。上传后默认私密；公开文件改为私密会立即影响所有引用该文件的公开页面。识别为支持的图片或 MP4 时可内联查看，其他文件以附件下载。删除分阶段标记并在行锁内复核引用，文件操作失败后可重试。数据库记录和原始文件分开保存，备份时需同时保留数据库及上传目录。

## DDD 代码放置与依赖

沿用 `group-buy-me` 的接口与实现分层。Java 根包为 `daoha.top`。

| Maven 模块 | 文件位置 | 职责 |
|---|---|---|
| `blog-api` | [api](blog-api/src/main/java/daoha/top/api)、`api/dto`、`api/response` | 定义外部调用契约、请求与响应。 |
| `blog-trigger` | [trigger/http](blog-trigger/src/main/java/daoha/top/trigger/http) | Controller 实现 API 接口，绑定 HTTP 路由，取得可信登录身份，转换响应。 |
| `blog-domain` | [domain](blog-domain/src/main/java/daoha/top/domain) 下各业务的 `service`、`model`、`adapter/repository`、`adapter/port` | 维护业务规则和事务，定义所需仓储与外部能力。 |
| `blog-infrastructure` | [adapter/repository](blog-infrastructure/src/main/java/daoha/top/infrastructure/adapter/repository)、[dao](blog-infrastructure/src/main/java/daoha/top/infrastructure/dao)、[dao/po](blog-infrastructure/src/main/java/daoha/top/infrastructure/dao/po)、`adapter/port` | 仓储实现调用 DAO，转换 PO 与领域模型；存储和密码哈希由适配器实现。 |
| `blog-app` | 启动类、[Mapper XML](blog-app/src/main/resources/mybatis/mapper)、环境配置、页面及集成测试 | 装配模块、加载 SQL 与静态资源。 |
| `blog-types` | `types/enums`、`types/exception`、`types/model` | 提供共享响应码、业务异常和分页结果。 |

本工程内，`app → trigger + infrastructure`，`trigger → api + domain + types`，`infrastructure → domain`，`domain → types`，`api` 为独立契约模块。

以公开文章详情为例，[IPublicArticleService](blog-api/src/main/java/daoha/top/api/IPublicArticleService.java) 定义对外方法，[PublicArticleController](blog-trigger/src/main/java/daoha/top/trigger/http/PublicArticleController.java) 实现该契约。[ArticleQueryService](blog-domain/src/main/java/daoha/top/domain/content/service/query/ArticleQueryService.java) 通过领域内的 [IArticleRepository](blog-domain/src/main/java/daoha/top/domain/content/adapter/repository/IArticleRepository.java) 查询；运行时注入 [ArticleRepository](blog-infrastructure/src/main/java/daoha/top/infrastructure/adapter/repository/ArticleRepository.java)，由它调用 [IArticleDao](blog-infrastructure/src/main/java/daoha/top/infrastructure/dao/IArticleDao.java) 及[文章 Mapper XML](blog-app/src/main/resources/mybatis/mapper/article_mapper.xml)。数据库 JSON 和 UTC 时间的转换集中在仓储实现。更换数据库时，应同时核对约束、行锁与时间语义。

## 回归验证

在独立 MySQL 测试实例中初始化相同的七表结构。原始脚本固定使用 `personal_site`；若在同一实例另建测试库，准备测试副本时把建库语句和建表脚本的 `USE` 指向同一个测试库，再将 `SPRING_DATASOURCE_URL` 指向该库。设置对应数据库凭据后，从项目根目录运行：

```powershell
mvn -pl blog-app -am "-Dtest=*IT" "-Dsurefire.failIfNoSpecifiedTests=false" test
```

[DAO 集成测试](blog-app/src/test/java/daoha/top/test/dao)验证 MySQL 约束、查询条件及版本更新。[HTTP 集成测试](blog-app/src/test/java/daoha/top/test/http)启动真实服务端口，覆盖登录、写作、分类、可见性、回收恢复、媒体上传与下载、展示及配置。报告由 Maven 写入 `blog-app/target/surefire-reports/`。



