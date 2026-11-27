-- 个人网站 · 2025 年下半年阅读归档（可选内容，MySQL 8.0.13+）
-- 在已初始化的 personal_site 上用 mysql 客户端批量执行，遇错即停。
-- 默认归属已启用的 admin；其他站主可在同一连接中先 SET @archive_owner_login = '登录名'。
-- 文章的阅读日期按上海时区编排；行创建、修改时间保留数据库实际写入时间。
-- 重跑时按站主与 slug 跳过已有稿件（含编辑过或已回收的稿件），保留现有内容。
USE personal_site;
SET NAMES utf8mb4 COLLATE utf8mb4_0900_as_cs;
SET @archive_owner_login = COALESCE(NULLIF(TRIM(@archive_owner_login), ''), 'admin');

-- 仅当前连接使用。若站主不存在，非空约束会在写业务数据前中止导入。
CREATE TEMPORARY TABLE archive_2025_owner (owner_id BIGINT NOT NULL PRIMARY KEY);
START TRANSACTION;
INSERT INTO archive_2025_owner (owner_id)
VALUES ((SELECT id FROM admin_user WHERE username = @archive_owner_login AND status = 'ENABLED' FOR UPDATE));

INSERT INTO category (name, slug, sort_order)
SELECT src.name, src.slug, src.sort_order
FROM (
    SELECT '程序札记' AS name,
           'engineering-notes' AS slug,
           10 AS sort_order
    UNION ALL
    SELECT '纸上阅读',
           'paper-and-reading',
           20
    UNION ALL
    SELECT '日常观察',
           'everyday-observations',
           30
) AS src
LEFT JOIN category AS existing ON existing.slug = src.slug
WHERE existing.id IS NULL;
SET @added_categories = ROW_COUNT();

-- 八篇归档文章及三个独立页。独立页分别供“关于我”和两个工具入口读取。
INSERT INTO article (owner_id, slug, article_type, category_id, title, summary, body_markdown,
                     tags, visibility, status, content_date, published_at)
SELECT author.owner_id, src.slug, src.article_type, c.id, src.title, src.summary,
       src.body_markdown, src.tags, 'PUBLIC', 'PUBLISHED', DATE(src.local_publication),
       CONVERT_TZ(src.local_publication, '+08:00', '+00:00')
FROM (
    SELECT 'when-publish-times-tie' AS slug,
           'TECH' AS article_type,
           'engineering-notes' AS category_slug,
           '同一分钟的两篇文章，该让谁排在前面' AS title,
           '拿四张纸片排一次序，就能看出文章目录为什么需要第二个排序条件。' AS summary,
           '假设一页只放两篇文章。把四张纸片写上发布时间，一张是九点零一分，两张是九点整，还有一张是八点半。排第一和排最后都好办，麻烦在中间。只按时间排序，那两张九点整的纸片谁先出现，都符合要求。数据库也只能保证你明确写下的顺序。

文章目录可以把规则定得更细一些。先比较发布时间，同一时刻再比较文章 ID。对应的 SQL 很短。

```sql
ORDER BY published_at DESC, id DESC
```

试验时，特意把两篇同一时刻的文章分到相邻两页，比反复刷新第一页更容易看出区别。还有一个边界。如果翻到第二页之前刚好又发布了一篇，按页码取数仍会挪位。第二个排序条件解决的是平局。想接着原来的位置往下读，还得记住上一页末尾那篇的时间和 ID。' AS body_markdown,
           JSON_ARRAY('MySQL', '分页') AS tags,
           '2025-07-17 20:36:00' AS local_publication
    UNION ALL
    SELECT 'margin-reading-marks',
           'LIFE',
           'paper-and-reading',
           '书页边上，三种记号就够了',
           '一笔短线、一个问号、一支往回指的小箭头，各管一件下次翻书时还用得上的事。',
           '铅笔跟着眼睛走得太快，一页书读到底，每一段旁边都画了线。过几天再翻，整页像围了一圈栏杆，真正想找的那句话反倒看不见了。

给手里的铅笔少派几件差事。短线只留给想再读出声的句子，落在页边，和那一行齐平。拿不准的地方画问号，再添两三个字。譬如「谁在说」，往后翻到对话的末尾，折回来就知道要补哪一处。第三个记号是向左的小箭头，后面一定跟页码。它告诉下一次翻书的人，前面还有一句话值得并排看。

借来的书也能这么读。把三个记号连同页码写在一条窄纸上，夹进封底。读完再把纸条抽出来，最想留下的往往只有一个没找到答案的问号。',
           JSON_ARRAY('阅读', '纸笔'),
           '2025-08-03 16:28:00'
    UNION ALL
    SELECT 'when-the-rain-stops',
           'DIARY',
           'everyday-observations',
           '雨停以后，还能听见几场雨',
           '屋檐、树叶和路上的车轮，各自多留了一小会儿雨声。',
           '雨什么时候算停？只听窗外，并不容易说准。最先消失的是那一大片匀匀的响声，像有人渐渐松开手指。隔一小会儿，近处忽然又落下三四滴，声音比刚才整场雨还清楚。

屋檐的水有自己的节拍。头一滴过后，第二滴常常紧跟着，第三滴却要等。树叶上的水就没那么守时，攒到叶尖一低头才一起落下来。远一点的路上，车轮碾过积水，一声由近到远的沙响，又让人疑心雨重新下大了。

这页日记想留住的，是最后两滴之间那段安静。玻璃上还有水纹，天也没亮多少，平时听不见的声音已经回来了。合上书时纸张轻轻一碰，竟也像窗外的一滴。',
           JSON_ARRAY('雨天', '声音'),
           '2025-08-24 19:12:00'
    UNION ALL
    SELECT 'dates-and-instants',
           'TECH',
           'engineering-notes',
           '九月一日该存成哪一种时间',
           '日记日期和发布时间常常并排出现在表单里，却需要两种不同的时间类型。',
           '写下「九月一日」时，先想想读者换个时区，它还应不应该是九月一日。日记封面上的日期应该原样保留。Java 的 `LocalDate` 正合适，表单里一串 `2025-09-01` 就能说清楚，不必替它补上午夜零点。

点击发布则是另一回事。上海的九月一日零点十分，对应 UTC 的八月三十一日十六点十分。两处的钟都走得很准，说的也是同一个瞬间。这类数据可以用 `Instant` 表示，显示时再选站点时区。

一个很省事的检查方法，是把页面的展示时区从上海改成 UTC，挑一条靠近午夜的记录看。发布时间可以跨到前一天，日记封面仍该写着九月一日。这样一眼就能发现，哪一个字段在传来传去的途中被偷偷换了含义。',
           JSON_ARRAY('Java', '时间'),
           '2025-09-09 21:07:00'
    UNION ALL
    SELECT 'a-bookmark-with-a-question',
           'LIFE',
           'paper-and-reading',
           '在书里留一张能接着读的纸条',
           '给中途合上的书留一句具体的问题，下次翻开，能少花一点时间找回上次读到哪儿。',
           '书签能记住页码，却记不住读到这里时脑子里装着什么。一本书搁上十来天，再翻到折好的那一页，往往每个字都认得，前后两段却接不上。可以试试在书签背面添一句话。

比如读到一段关于老街的描写，随手记「留意下一页，卖伞的人还会不会出现」。这句话很小，小到不用概括整章，也没什么写得漂亮的负担。下次夹着它翻开书，只需往前扫两段，那个卖伞的人就能把注意力领回去。

纸条最好就用手边的废纸，窄到夹得进书脊，宽到能写一行。等问题有了答案，给它画一个圈。和[页边的问号](/articles/margin-reading-marks)一样，留下来的这点痕迹，至少能告诉你当时为什么愿意在这一页停一停。',
           JSON_ARRAY('阅读', '纸笔'),
           '2025-10-19 15:43:00'
    UNION ALL
    SELECT 'keep-a-readable-slug',
           'TECH',
           'engineering-notes',
           '改标题时，把旧书签留住',
           '一篇文章会改好几次标题。先给它选一段耐用的网址，后来收藏它的人就少一次扑空。',
           '草稿的标题叫「时间」，改着改着成了「九月一日该存成哪一种时间」。标题总算把问题讲清楚了。假如编辑器在每次修改时都跟着重算网址，上周发给朋友的链接却会突然打不开。

这个站点的文章地址形如 `/articles/dates-and-instants`。末尾那段 `slug` 适合在第一次定稿时花一点工夫。挑出两三个真正能辨认内容的词，用短横线隔开。写到第三版也未必过时的词，比 `new`、`latest` 或 `final` 更耐用。[那篇日期笔记](/articles/dates-and-instants)用的就是这样的地址。

还有一个小检查。修改标题之前先复制详情页链接，保存之后另开标签页，把刚才那串原样贴进去。能读到新标题和原来的文章，手里这张书签就还算数。',
           JSON_ARRAY('网址设计', '写作'),
           '2025-11-06 20:52:00'
    UNION ALL
    SELECT 'a-number-in-the-recipe',
           'LIFE',
           'everyday-observations',
           '菜谱上，留下哪个数字',
           '煎一张葱油饼，锅边那一勺水，比抄下一个精确到秒的时间更值得记住。',
           '假设要给下次做葱油饼的自己留张便条，纸只够记一个数字。面团醒了几分钟、锅烧了几成热、翻面等了多少秒，似乎都该留下。可换一口厚底锅，火还是那一档，秒针走到同一格，饼底的颜色已经不同了。

与其急着记时间，可以先记这回和面时，碗底最后剩了几勺水。面粉吸水有差别，先留一勺在碗里，摸摸面团，再决定要不要添进去。比起一句「加适量清水」，下一次至少有个可以下手的地方。

至于何时翻面，纸边留五个字也够了：边缘鼓小泡。揭起一角，底面有了浅浅的金斑，就把锅铲伸进去。一个数字加一个眼睛认得的模样，这张小纸条已经能帮上忙。',
           JSON_ARRAY('厨房', '日常'),
           '2025-11-23 11:34:00'
    UNION ALL
    SELECT 'half-an-hour-before-dark',
           'DIARY',
           'everyday-observations',
           '冬至，给天黑以前留半小时',
           '一张冬日下午的待办纸上，也可以给窗边那点光留个位置。',
           '冬至这天，想给下午留半小时空白。摊开的纸上可以先写几件很小的事，洗杯子，叠好桌角的围巾，读完夹着书签的那三页。写到最后才觉得，连一段空白也填满，实在有点好笑。最后一行还是留给铅笔淡淡的印子吧。

冬天窗边的光有一种很实在的用处。杯子举起来，哪里还有一小块茶渍，看得清清楚楚。等光从杯沿退到桌面，再退到墙角，自然就到了该开灯的时候。半小时有没有坐足，倒不用查。

把这点念头记在十二月的页底。明年再翻回来，大概不会记得那三页书讲了什么，但愿还能想起来，事情做了一半，遇见一块好看的光，也可以把杯子放下，等一等再忙。',
           JSON_ARRAY('冬至', '日常'),
           '2025-12-21 16:18:00'
    UNION ALL
    SELECT 'about',
           'PAGE',
           NULL,
           '关于这里',
           '代码、书页，以及一天里值得留住的小事。',
           '这间小站里有两张桌子。一张放键盘，记下那些要亲手试过才能弄明白的问题；另一张放书和纸，留给没必要马上得出结论的事。

第一次来，可以从这几篇读起：

- [同一分钟的两篇文章，该让谁排在前面](/articles/when-publish-times-tie)，用四张纸片想清楚数据库里的排序。
- [在书里留一张能接着读的纸条](/articles/a-bookmark-with-a-question)，琢磨中途合上一本书以后，怎样找到回去的路。
- [冬至，给天黑以前留半小时](/articles/half-an-hour-before-dark)，给一点窗边的光留个位置。

[作品集](/projects)里有本站的写作台，也有按主题整理的阅读索引。[工具目录](/tools)收着两张随时能翻出来用的小抄。挑眼前用得上的那页就好。',
           JSON_ARRAY('站点手记'),
           '2025-07-06 10:20:00'
    UNION ALL
    SELECT 'markdown-pocket-guide',
           'PAGE',
           NULL,
           'Markdown 口袋速查',
           '四种常用写法和一段可以直接复制的起稿模板。',
           '## 从一段能直接用的稿子开始

复制下面这段到编辑框，把方括号里的提示换成自己的内容。站点会单独显示文章标题，正文从二级标题开始就够了。

```markdown
## [一个具体的问题]

[用两句话交代为什么会遇到它。]

- 第一次尝试：
- 改动了什么：
- 怎样确认结果：

最后留个链接：[延伸阅读](/articles/when-publish-times-tie)。
```

## 四个最常回头查的细节

1. 标题井号后面留一个空格，例如 `## 方法`。
2. 两段文字之间空一行。段落里的普通换行不一定会换成新段落。
3. 文件名、字段名可以用一对反引号包起来，例如 `published_at`。
4. 链接先写方括号里的显示文字，再写圆括号里的地址，例如 `[文章目录](/articles)`。

改完后先预览列表、链接和代码三处，再读一遍开头。',
           JSON_ARRAY('Markdown', '写作'),
           '2025-09-18 19:40:00'
    UNION ALL
    SELECT 'reading-note-card',
           'PAGE',
           NULL,
           '一页书摘记录卡',
           '把页码、原句、自己的想法和下一次要追的问题放在一起。',
           '## 复制这张卡

```text
书名／版本：
页码／章节：
抄下的一句：
用自己的话重述：
我还想问：
下次从这里读：
```

页码和版本放在同一张卡上，下次借到不同版次时还可以靠章节找回原文。“抄下的一句”尽量短，完整的上下文留在书里；下一格合上书再填，看看自己究竟记住了什么。

## 填到哪里可以停

如果今天只想接着读，填好位置和最后一格就可以合上书。如果某个问题隔了几天还在脑子里，再回来补中间两格。卡片尾部最有用的一句，常常只是“再看看那个人为什么没有回答”。

另读：[在书里留一张能接着读的纸条](/articles/a-bookmark-with-a-question)。',
           JSON_ARRAY('阅读', '纸笔'),
           '2025-10-26 15:25:00'
) AS src
CROSS JOIN archive_2025_owner AS author
LEFT JOIN category AS c ON c.slug = src.category_slug
LEFT JOIN article AS existing ON existing.slug = src.slug AND existing.owner_id = author.owner_id
WHERE existing.id IS NULL;
SET @added_articles = ROW_COUNT();

INSERT INTO project (owner_id, slug, name, summary, body_markdown, tech_stack, development_stage, sort_order, status)
SELECT author.owner_id, src.slug, src.name, src.summary, src.body_markdown, src.tech_stack,
       src.development_stage, src.sort_order, 'PUBLISHED'
FROM (
    SELECT 'personal-writing-desk' AS slug,
           '个人写作台' AS name,
           '从自动保存的草稿到访客能读到的文章，一份以文字为中心的个人出版工具。' AS summary,
           '## 一篇文章是怎么走到读者面前的

草稿先把想法存下来，标题可以晚一点再取。编辑时自动保存草稿，正式发布时再决定哪些文字、哪些文件可以对访客开放。发布后的文章由作者手动提交修改。

访客端把同一份内容分成两种读法：列表只放摘要，让人容易挑选；点进详情，再留一整页给正文。文章地址和标题各用一个字段，改标题时可以保住原来的书签。

## 可以试一试

打开[文章目录](/articles)，按一个标签挑文章，再点回目录。对实现感兴趣的话，可以接着读[关于文章排序的笔记](/articles/when-publish-times-tie)。' AS body_markdown,
           JSON_ARRAY('Java', 'Spring Boot', 'MySQL', 'MyBatis') AS tech_stack,
           'MAINTAINING' AS development_stage,
           10 AS sort_order
    UNION ALL
    SELECT 'paper-reading-index',
           '纸上阅读索引',
           '把页边记号、书签上的提问和一张书摘卡串成一条可以跟着走的阅读路线。',
           '一本书摊在面前、读到半途放下、读完想留下点什么，这三个时刻需要的纸条其实不一样。这份小索引按使用时机收了三页：

1. **正读着。** 翻开[页边记号](/articles/margin-reading-marks)，先看看哪一种符号值得占掉一点页边空白。
2. **准备合上。** 写一张[带问题的书签](/articles/a-bookmark-with-a-question)，给下次翻书留个落脚点。
3. **想留存。** 复制[书摘记录卡](/articles/reading-note-card)，只挑一处真正想回头看的地方。

也可以到[纸上阅读的文章列表](/articles?tag=阅读)慢慢挑。手边只有一支铅笔和一张废纸，就够用这份索引。',
           JSON_ARRAY('Markdown'),
           'COMPLETED',
           20
) AS src
CROSS JOIN archive_2025_owner AS author
LEFT JOIN project AS existing ON existing.slug = src.slug AND existing.owner_id = author.owner_id
WHERE existing.id IS NULL;
SET @added_projects = ROW_COUNT();

INSERT INTO tool_catalog (owner_id, slug, name, description, entry_url, sort_order, visibility, status)
SELECT author.owner_id, src.slug, src.name, src.description, src.entry_url, src.sort_order, 'PUBLIC', 'PUBLISHED'
FROM (
    SELECT 'markdown-quick-reference' AS slug,
           'Markdown 口袋速查' AS name,
           '写到一半忘了链接括号怎么摆，或者想给技术笔记起个头，可以来这里翻一下。打开后先是一段可复制的稿子，接着是标题、段落、行内代码和链接四种写法。' AS description,
           '/articles/markdown-pocket-guide' AS entry_url,
           10 AS sort_order
    UNION ALL
    SELECT 'reading-card-template',
           '一页书摘记录卡',
           '适合夹在书里，也适合复制进笔记软件。打开卡片，填上版本、页码和想留住的一句话。未读完的书可以只填“下次从这里读”，回头接着写。',
           '/articles/reading-note-card',
           20
) AS src
CROSS JOIN archive_2025_owner AS author
LEFT JOIN tool_catalog AS existing ON existing.slug = src.slug AND existing.owner_id = author.owner_id
WHERE existing.id IS NULL;
SET @added_tools = ROW_COUNT();

COMMIT;
DROP TEMPORARY TABLE archive_2025_owner;
SELECT @added_categories AS added_categories, @added_articles AS added_articles_and_pages,
       @added_projects AS added_projects, @added_tools AS added_tools;
