# 个人网站

这是个人网站的 Java 17 / Spring Boot 后端。MyBatis 从 MySQL 读取文章、作品、工具和站点设置。浏览器中的访客网站和站主写作台由相邻的 [blog-front 前端项目](../blog-front/README.md) 提供，使用同源 HTTP 接口读取内容、写作和管理媒体。

## 本地启动

需要 JDK 17、Maven（推荐 3.9.x）和可连接的 MySQL。开发配置使用 `127.0.0.1:3306/personal_site`；初始化方案在 MySQL 8.0.13 上验证。首次建新库时按顺序执行[建库脚本](docs/dev-ops/mysql/sql/00_create_personal_site.sql)与[七表初始化脚本](docs/dev-ops/mysql/sql/personal_site_v1_7_tables.sql)。已有本项目库可直接启动。初始化脚本写入五项站点配置，同名对象会报错。

本地站主建好后，可选用[2025 年下半年阅读归档](docs/dev-ops/mysql/sql/personal_site_archive_2025_h2.sql)填充首页、作品集和工具目录。脚本默认使用 `admin`，可在同一数据库连接中设置 `@archive_owner_login` 指定已有站主。重复执行会按网址标识跳过已导入的内容。

Windows 下在项目根目录运行[启动脚本](start-local.ps1)。第一次创建站主账号时使用：

```powershell
.\start-local.ps1 -BootstrapAdmin
```

脚本会在缺少配置时提示输入数据库密码及首次建号凭据，密码输入隐藏。首次建号只在管理员表为空时进行，登录名统一为小写，密码至少 12 个字符且 UTF-8 长度最多 72 字节。后续运行 `.\start-local.ps1`，打开[公开站点设置接口](http://127.0.0.1:8091/api/v1/settings)确认后端可用。另在相邻的 `blog-front` 目录运行 `npm start`，从[前端首页](http://127.0.0.1:5173/)进入网站与写作台。用 `-Port` 切换本次监听端口，按 Ctrl+C 停止前台运行的服务。

在 IDEA 中直接运行 `daoha.top.Application` 时，将工作目录设为项目根目录。可以在运行配置的环境变量中设置 `PERSONAL_SITE_DB_PASSWORD`，也可以将 `PERSONAL_SITE_DB_PASSWORD=本机MySQL密码` 写入根目录下的 `config/application-dev.properties`。此文件仅用于本机开发，Git 会忽略它。修改后重新运行应用即可生效。

已有工作区如曾打包过后端内置网页，升级时可先保存所需的 `target/` 验收记录，停止旧服务后执行一次 `mvn -pl blog-app -am clean package -DskipTests`。Maven 会从当前源码重新生成资源与应用包。

| 环境变量 | 用途 |
|---|---|
| `PERSONAL_SITE_DB_PASSWORD` | MySQL 连接密码。数据库账号与 JDBC 地址可通过 `SPRING_DATASOURCE_USERNAME`、`SPRING_DATASOURCE_URL` 覆盖。 |
| `PERSONAL_SITE_ADMIN_USERNAME`、`PERSONAL_SITE_ADMIN_PASSWORD` | 首次初始化站主的登录名和密码；可由启动脚本询问。首次建号完成后，日常启动只需要数据库凭据。 |
| `PERSONAL_SITE_UPLOAD_DIR` | 本机媒体目录，对应配置项 `personal-site.upload-dir`。默认使用启动工作目录下的 `data/uploads`。 |

## 页面与接口

前端联调使用 [OpenAPI 3.0.3 接口文档](docs/api/openapi.yaml)。将该文件导入 Apifox、Postman 或本地 Swagger 工具即可查看 39 个操作的参数、请求体、返回字段及错误。下面的路径对照和写作示例可用于开发第一个页面。

独立前端的公开页面有 `/`、`/articles`、`/articles/{slug}`、`/projects`、`/projects/{slug}`、`/tools`、`/catalog/tools/{slug}` 和 `/about`。“关于我”读取 slug 为 `about` 的公开独立页面。工具目录详情中的访问入口可以指向独立工具。Markdown 正文支持本地媒体地址 `/media/{id}`，浏览器渲染时关闭原始 HTML。

以下业务接口以 `/api/v1` 为前缀，文件字节独立从 `/media/{id}` 读取。JSON 响应使用 `{code, info, data}`；分页数据使用 `{items, total}`，分类列表直接返回数组。

| 模块 | 公开入口 | 写作台入口与操作 |
|---|---|---|
| 内容 `content` | `GET /articles` 支持类型、分类、精确标签、关键词和分页，只读取摘要列；`GET /articles/{slug}` 返回正文。 `GET /categories` 返回含公开分区文章的分类。 | `/admin/articles` 创建草稿、分页；`/{id}` 查看、保存；`PUT /{id}/autosave` 自动保存草稿；`POST /{id}/{publish\|offline\|trash\|restore}` 变更状态。`/admin/categories` 列出、添加分类，`/{id}` 支持改名、排序与删除。 |
| 展示 `showcase` | `GET /projects`、`GET /tools` 及各自的 `/{slug}` 详情。作品可按开发阶段、技术栈筛选。 | `/admin/projects`、`/admin/tools` 支持草稿、修改、上下线、回收和恢复。项目阶段与发布状态独立；工具目录另有公开或私密属性。 |
| 媒体 `media` | `GET /media/{id}` 返回已就绪的公开文件；登录的所有者也可读取自己的已就绪私密文件。 | `GET /admin/media` 分页，`POST /admin/media` 用 multipart 的 `file` 字段上传；`PUT /admin/media/{id}/visibility` 改可见性，`DELETE /admin/media/{id}` 删除。 |
| 身份 `identity` | 访客公开阅读无需登录。 | `POST /admin/session` 登录，`GET /admin/session` 查询当前身份，`DELETE /admin/session` 退出。会话使用服务端签发的 HttpOnly Cookie；后台请求核对账号启用状态和会话版本。 |
| 配置 `settings` | `GET /settings` 读取站名、简介、网站时区与每页条数。 | `GET /admin/settings` 查看配置，`PUT /admin/settings/{key}` 按键保存。每页条数支持 1–100，站点时区使用有效时区名称。设置页用 `GET /admin/settings/storage-providers` 读取本次部署已启用的存储方式。 |

管理端写请求（含登录与上传）须同源，并带 `X-Blog-Request: 1`。写作台自动附上。非法输入返回 400，未登录管理请求返回 401，未通过来源校验的请求返回 403，版本冲突返回 409。私密、草稿、下线、回收站和缺失的文章在公开详情接口统一返回 404。

### 前端接入

本地默认后端地址为 `http://127.0.0.1:8091`。浏览器使用相对 URL。若开发服务器另开端口，把 `/api` 和 `/media` 都代理至后端，保持浏览器的 Origin 与后端识别的请求协议、Host、端口一致。打开写作台先调 `GET /api/v1/admin/session`，收到 401 就显示登录页。登录成功后由浏览器自动携带 HttpOnly 会话 Cookie。

| 界面 | 调用顺序与字段 |
|---|---|
| 首页与文章列表 | 先读 `GET /api/v1/settings`。接口分页默认 `page=1&size=20`，跟随站点设置时显式传 `size=page_size`。文章按 `type`、`categoryId`、`tag`、`keyword` 筛选。分类接口的 `data` 是数组。 |
| 文章详情与关于我 | 用列表的 `slug` 取公开详情，渲染 `bodyMarkdown`。默认列表省略独立页，关于我用 `GET /api/v1/articles/about`。Markdown 渲染关闭原始 HTML。 |
| 作品与工具 | 作品详情取 `/api/v1/projects/{slug}`。工具详情取 `/api/v1/tools/{slug}`，“进入工具”按钮使用响应中的 `entryUrl`。作品和工具的管理端都用数字 `id`。 |
| 媒体选择器 | 用 `FormData` 的 `file` 字段上传，单文件上限 25 MB，由浏览器生成 multipart 的 Content-Type。取返回的 `id` 填入 `coverMediaId` 或 `iconMediaId`，正文插入 `![说明](/media/{id})`。文件默认私密，需要公开展示时先改媒体可见性。 |
| 站点设置 | 同时读取 `/api/v1/admin/settings` 和 `/api/v1/admin/settings/storage-providers` 生成表单。保存每页条数发送 `{"value":12}`；时区等文本键发送字符串。 |

下面的请求函数适用于 JSON 业务接口。页面显示文件时直接使用 `/media/{id}` 作为图片地址或下载链接。

```js
async function api(path, { method = 'GET', body } = {}) {
  const headers = { Accept: 'application/json' };
  const multipart = body instanceof FormData;
  if (method !== 'GET' && path.startsWith('/admin/')) headers['X-Blog-Request'] = '1';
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
  summary: null, bodyMarkdown: '## 开始写作', categoryId: null,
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
| `blog-app` | 启动类、[Mapper XML](blog-app/src/main/resources/mybatis/mapper)、环境配置及集成测试 | 装配 HTTP 服务、存储和数据库访问模块。 |
| `blog-types` | `types/enums`、`types/exception`、`types/model` | 提供共享响应码、业务异常和分页结果。 |

本工程内，`app → trigger + infrastructure`，`trigger → api + domain + types`，`infrastructure → domain`，`domain → types`，`api` 为独立契约模块。

以公开文章详情为例，[IPublicArticleService](blog-api/src/main/java/daoha/top/api/IPublicArticleService.java) 定义对外方法，[PublicArticleController](blog-trigger/src/main/java/daoha/top/trigger/http/PublicArticleController.java) 实现该契约。[ArticleQueryService](blog-domain/src/main/java/daoha/top/domain/content/service/query/ArticleQueryService.java) 通过领域内的 [IArticleRepository](blog-domain/src/main/java/daoha/top/domain/content/adapter/repository/IArticleRepository.java) 查询；运行时注入 [ArticleRepository](blog-infrastructure/src/main/java/daoha/top/infrastructure/adapter/repository/ArticleRepository.java)，由它调用 [IArticleDao](blog-infrastructure/src/main/java/daoha/top/infrastructure/dao/IArticleDao.java) 及[文章 Mapper XML](blog-app/src/main/resources/mybatis/mapper/article_mapper.xml)。数据库 JSON 和 UTC 时间的转换集中在仓储实现。更换数据库时，应同时核对约束、行锁与时间语义。

### 如何扩展发布与存储

[PublicationRuleFactory](blog-domain/src/main/java/daoha/top/domain/publication/service/factory/PublicationRuleFactory.java) 负责装配文章、作品和工具的发布规则。三个领域模型分别定义自己的发布条件，例如文章需要标题、工具需要可访问的入口。保存时按顺序检查发布必填项、领域关联和媒体。新增三类内容共用的发布要求时，在工厂的发布分支加入规则；仅针对工具的要求放在工具模型内。下表中的动作针对已保存的版本。

| 动作 | 进入仓储条件更新之前 |
|---|---|
| 发布、恢复已发布内容 | 验证原状态允许此次动作，检查发布必填项及媒体。向访客公开时，引用的媒体也须公开，并且所在的存储方式已经启用。 |
| 恢复草稿或已下线内容 | 验证记录在回收站，复核媒体归属和就绪状态，允许保留草稿中的私密引用。 |
| 下线、移入回收站 | 验证状态转换。即使先前引用的文件已失效，站主仍能撤下内容。 |

存储方式通过 [IFileStore](blog-domain/src/main/java/daoha/top/domain/media/adapter/port/IFileStore.java) 扩展。接入 COS 等库表已支持的存储类型时，在基础设施层提供实现，声明存储代码、展示名、分配新位置和读写删除行为，并在配置就绪时启用。应用启动时将实现交给 [FileStoreFactory](blog-domain/src/main/java/daoha/top/domain/media/service/factory/FileStoreFactory.java)，同一代码重复注册会导致启动失败。设置页和配置校验从工厂读取同一清单。切换默认方式只影响新上传，已有文件按每行记录的存储类型、桶和对象键读取或删除。

现有数据库允许 `LOCAL`、`COS` 和 `ALIYUN_OSS`。增加其他存储代码时，需要一并迁移 MySQL 中的 `validate_media_asset` 校验。

## 回归验证

在独立 MySQL 测试实例中初始化相同的七表结构。原始脚本固定使用 `personal_site`；若在同一实例另建测试库，准备测试副本时把建库语句和建表脚本的 `USE` 指向同一个测试库，再将 `SPRING_DATASOURCE_URL` 指向该库。设置对应数据库凭据后，从项目根目录运行：

```powershell
mvn -pl blog-app -am "-Dtest=*IT" "-Dsurefire.failIfNoSpecifiedTests=false" test
```

[DAO 集成测试](blog-app/src/test/java/daoha/top/test/dao)验证 MySQL 约束、查询条件及版本更新。[HTTP 集成测试](blog-app/src/test/java/daoha/top/test/http)启动真实服务端口，覆盖登录、写作、分类、可见性、回收恢复、媒体上传与下载、展示及配置。报告由 Maven 写入 `blog-app/target/surefire-reports/`。



