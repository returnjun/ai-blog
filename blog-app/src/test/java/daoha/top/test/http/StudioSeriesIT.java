package daoha.top.test.http;

import daoha.top.domain.content.model.entity.ManagedArticle;
import daoha.top.domain.content.model.valobj.ArticleContent;
import daoha.top.domain.content.model.valobj.PublicationTimeChange;
import daoha.top.domain.content.service.ArticleManagementService;
import daoha.top.domain.content.service.ArticleScheduleService;
import daoha.top.domain.content.service.ArticleSeriesService;
import daoha.top.domain.publication.model.valobj.PublicationAction;
import daoha.top.domain.studioai.StudioAgent.SeriesIntent;
import daoha.top.domain.studioai.StudioAgent.State;
import daoha.top.domain.studioai.StudioAiStore;
import daoha.top.domain.studioai.StudioAiStore.Work;
import daoha.top.domain.studioai.StudioSeries;
import daoha.top.infrastructure.dao.IAdminUserDao;
import daoha.top.types.exception.SiteException;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.Set;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import static org.junit.jupiter.api.Assertions.*;

/** 工具直接使用真实站主、对话及任务租约。每轮从 MySQL 读回上下文，并独立核对文章和专栏。 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class StudioSeriesIT {
    @Autowired StudioSeries tools;
    @Autowired daoha.top.domain.studioai.StudioAgentWriter writer;
    @Autowired StudioAiStore store;
    @Autowired ArticleSeriesService series;
    @Autowired ArticleManagementService articles;
    @Autowired ArticleScheduleService schedules;
    @Autowired IAdminUserDao admins;
    @Autowired TestRestTemplate http;
    @Autowired JdbcTemplate db;
    private AdminHttpFixture author;
    private long owner, conversation;
    private State previous;

    @BeforeEach void start() {
        author = AdminHttpFixture.create(admins, http);
        owner = author.id();
        conversation = store.create(owner).id();
        previous = new State("", null, null, List.of(), List.of(), List.of());
    }

    private void clean(long user) {
        db.update("DELETE FROM studio_ai_conversation WHERE owner_id=?", user);
        db.update("DELETE FROM article WHERE owner_id=?", user);
        db.update("DELETE FROM article_series WHERE owner_id=?", user);
    }

    @AfterEach void finish() {
        if (author != null) try (var account = author) { clean(account.id()); }
    }

    private Work begin(String text) {
        String key = UUID.randomUUID().toString();
        var turn = store.begin(owner, conversation, key, text, List.of(), "AUTO", null, null, "gpt-4o");
        return new Work(owner, conversation, key, text, List.of(), List.of(), "AUTO", null, turn.model(), turn.lease());
    }

    private String reply(Work work) {
        previous = store.agentState(owner, conversation, work.requestId());
        assertNotNull(previous);
        var history = store.recentCompleted(owner, conversation, 2);
        assertEquals(2, history.size());
        var answer = history.get(1);
        assertEquals(work.requestId(), answer.requestId());
        assertNull(answer.articleSlug());
        return answer.content();
    }

    private String run(String text, String operation, String target, Map<String, Object> fields) {
        var work = begin(text);
        tools.run(work, new SeriesIntent(operation, target, text, fields), previous);
        return reply(work);
    }

    private ArticleContent content(String title, String visibility, Long id) {
        return new ArticleContent("series-" + UUID.randomUUID(), "TECH", title, null, "正文 " + title,
                null, List.of("准备"), visibility, null, null, id);
    }

    private ManagedArticle draft(String title, Long id) {
        return articles.create(owner, content(title, "PRIVATE", id));
    }

    private ManagedArticle publish(String title, String visibility, Long id) {
        var article = articles.create(owner, content(title, visibility, id));
        return articles.transition(owner, article.id(), article.version(), PublicationAction.PUBLISH);
    }

    private List<Map<String, Object>> contents() {
        return db.queryForList("""
                SELECT id,slug,title,article_type,body_markdown,CAST(tags AS CHAR) AS tags,status,visibility,
                       published_at,scheduled_at,deleted_at
                FROM article WHERE owner_id=? ORDER BY id
                """, owner);
    }

    private Long membership(long article) {
        return db.queryForObject("SELECT series_id FROM article WHERE id=?", Long.class, article);
    }

    private long version(long id) {
        return db.queryForObject("SELECT series_version FROM article_series WHERE id=?", Long.class, id);
    }

    private void assertOrder(long id, Long... expected) {
        assertEquals(List.of(expected), db.queryForList("""
                SELECT a.id FROM article a JOIN article_series_position p ON p.article_id=a.id
                WHERE a.owner_id=? AND a.series_id=? ORDER BY p.sort_index
                """, Long.class, owner, id));
    }

    @Test void createsListsReadsRenamesAndChangesMembershipWithoutEditingArticles() {
        var first = publish("简历准备", "PUBLIC", null);
        var second = draft("面试复盘", null);
        var before = contents();
        String ref = "#" + first.id();
        run("新建专栏「实习」并加入文章 " + ref, "create_series", "",
                Map.of("name", "实习", "articles", List.of(ref)));
        long id = db.queryForObject("SELECT id FROM article_series WHERE owner_id=? AND name='实习'", Long.class, owner);
        assertEquals(id, membership(first.id()));
        assertEquals(first.id(),previous.articleId());
        assertEquals(id, previous.series().id());
        assertEquals(version(id), previous.series().version());
        assertTrue(run("查看专栏列表", "list_series", "", Map.of()).contains("实习"));
        assertTrue(run("查看专栏 #" + id, "read_series", "#" + id, Map.of()).contains("简历准备"));
        run("把刚才的专栏改名为「实习面试」", "rename_series", "LAST", Map.of("name", "实习面试"));
        assertEquals("实习面试", db.queryForObject("SELECT name FROM article_series WHERE id=?", String.class, id));
        run("把文章「面试复盘」加入专栏「实习面试」", "set_article_series", "实习面试",
                Map.of("articles", List.of("面试复盘")));
        assertEquals(id, membership(second.id()));
        run("从专栏「实习面试」移出文章 " + ref, "remove_series_articles", "实习面试",
                Map.of("articles", List.of(ref)));
        assertNull(membership(first.id()));
        assertEquals(id, membership(second.id()));
        assertEquals(before, contents());
    }

    @Test void reordersAllMembersThenMovesOneAtATimeWithoutChangingArticleVersions() {
        long id = series.create(owner, "面试").id();
        long a = draft("简历", id).id(), b = draft("笔试", id).id(), c = draft("面谈", id).id();
        var before = db.queryForList("SELECT id,version FROM article WHERE owner_id=? ORDER BY id", owner);
        run("把专栏「面试」的文章按「简历」「笔试」「面谈」排序", "reorder_series", "面试",
                Map.of("articles", List.of("简历", "笔试", "面谈")));
        assertOrder(id, a, b, c);
        String ref = "#" + c;
        run("把专栏「面试」的文章 " + ref + " 移到第 1 位", "move_series_article", "面试",
                Map.of("article", ref, "position", "1"));
        assertOrder(id, c, a, b);
        run("把专栏「面试」的文章「简历」下移一位", "move_series_article", "面试",
                Map.of("article", "简历", "position", "DOWN"));
        assertOrder(id, c, b, a);
        run("把专栏「面试」的文章「笔试」上移一位", "move_series_article", "面试",
                Map.of("article", "笔试", "position", "UP"));
        assertOrder(id, b, c, a);
        run("把专栏「面试」的文章「笔试」移到最后", "move_series_article", "面试",
                Map.of("article", "笔试", "position", "END"));
        assertOrder(id, c, a, b);
        assertEquals(before, db.queryForList("SELECT id,version FROM article WHERE owner_id=? ORDER BY id", owner));
    }

    @Test void deletionRequiresAnotherTurnAndOnlyDetachesAllPublicationStates() {
        long id = series.create(owner, "经历").id();
        publish("简历", "PUBLIC", id);
        publish("复盘", "PRIVATE", id);
        draft("提纲", id);
        var trash = draft("旧稿", id);
        articles.transition(owner, trash.id(), trash.version(), PublicationAction.TRASH);
        schedules.schedule(owner, null, null, content("预告", "PUBLIC", id),
                new PublicationTimeChange(true, Instant.now().plusSeconds(3600)), List.of());
        var before = contents();
        var versions = db.queryForList("SELECT version FROM article WHERE owner_id=? ORDER BY id", Integer.class, owner);
        long current = version(id);
        assertTrue(run("删除专栏「经历」", "delete_series", "经历", Map.of()).contains("确认删除"));
        assertTrue(previous.series().deletePending());
        assertEquals(id, previous.series().id());
        assertEquals(current, previous.series().version());
        assertEquals(current, version(id));
        assertEquals(before.size(), db.queryForObject("SELECT COUNT(*) FROM article WHERE series_id=?", Integer.class, id));
        var work = begin("确认删除");
        assertTrue(tools.confirm(work, previous));
        reply(work);
        assertEquals(0, db.queryForObject("SELECT COUNT(*) FROM article_series WHERE id=?", Integer.class, id));
        assertEquals(before, contents());
        assertEquals(versions.stream().map(v -> v + 1).toList(), db.queryForList(
                "SELECT version FROM article WHERE owner_id=? AND series_id IS NULL ORDER BY id", Integer.class, owner));
    }

    @Test void quotingConfirmationInANegatedMessageCannotAuthorizeDeletion() {
        long id = series.create(owner, "经历").id();
        var article = draft("保留", id);
        run("删除专栏「经历」", "delete_series", "经历", Map.of());
        assertTrue(previous.series().deletePending());
        var work = begin("不要确认删除");
        if (tools.confirm(work, previous)) reply(work);
        assertEquals(id, membership(article.id()));
        assertEquals("经历", db.queryForObject("SELECT name FROM article_series WHERE id=?", String.class, id));
    }

    @Test void manualEditsInvalidateLastAndMembershipChangeInvalidatesPendingDelete() {
        long id = series.create(owner, "准备").id();
        run("查看专栏「准备」", "read_series", "准备", Map.of());
        series.rename(owner, id, Long.toString(version(id)), "手动更新");
        run("把刚才的专栏改名为「旧会话」", "rename_series", "LAST", Map.of("name", "旧会话"));
        assertEquals("手动更新", db.queryForObject("SELECT name FROM article_series WHERE id=?", String.class, id));
        assertTrue(run("删除专栏「手动更新」", "delete_series", "手动更新", Map.of()).contains("确认删除"));
        var added = draft("新增", id);
        long current = version(id);
        var work = begin("确认删除");
        assertTrue(tools.confirm(work, previous));
        reply(work);
        assertEquals(current, version(id));
        assertEquals(id, membership(added.id()));
    }

    @Test void foreignTargetsAndInvalidBatchesNeverLeakOrPartiallyWrite() {
        long id = series.create(owner, "记录").id();
        long local = draft("本地", null).id();
        try (var other = AdminHttpFixture.create(admins, http)) {
            try {
                long foreign = series.create(other.id(), "另一位站主").id();
                long article = articles.create(other.id(), content("未公开标题", "PRIVATE", foreign)).id();
                String result = run("查看专栏 #" + foreign, "read_series", "#" + foreign, Map.of());
                assertFalse(result.contains("另一位站主") || result.contains("未公开标题"));
                run("把专栏 #" + foreign + " 改名为「越权」", "rename_series", "#" + foreign, Map.of("name", "越权"));
                assertEquals("另一位站主", db.queryForObject("SELECT name FROM article_series WHERE id=?", String.class, foreign));
                String refs = "#" + local + "、#" + article;
                var batch = List.of("#" + local, "#" + article);
                run("把文章 " + refs + " 加入专栏「记录」", "set_article_series", "记录", Map.of("articles", batch));
                run("新建专栏「合集」并加入文章 " + refs, "create_series", "", Map.of("name", "合集", "articles", batch));
                assertEquals(0, version(id));
                assertEquals(List.of(id), db.queryForList("SELECT id FROM article_series WHERE owner_id=?", Long.class, owner));
                assertNull(membership(local));
                assertEquals(foreign, membership(article));
            } finally { clean(other.id()); }
        }
    }

    @Test void rejectsNegationInventedArgumentsAmbiguousTitlesAndInvalidOrders() {
        long id = series.create(owner, "笔记").id();
        var a = draft("甲", id);
        var b = draft("乙", id);
        draft("同名", null);
        draft("同名", null);
        var before = series.detail(owner, id);
        run("不要删除专栏「笔记」", "delete_series", "笔记", Map.of());
        assertTrue(previous.series() == null || !previous.series().deletePending());
        assertEquals(before, series.detail(owner, id));
        run("不要把专栏「笔记」改名为「新名」", "rename_series", "笔记", Map.of("name", "新名"));
        run("把专栏「笔记」改名为「原话」", "rename_series", "笔记", Map.of("name", "改写"));
        run("把文章「同名」加入专栏「笔记」", "set_article_series", "笔记", Map.of("articles", List.of("同名")));
        run("从专栏「笔记」移出文章 #" + a.id(), "remove_series_articles", "笔记", Map.of("articles", List.of("#" + b.id())));
        run("把专栏「笔记」的文章按「甲」「甲」排序", "reorder_series", "笔记", Map.of("articles", List.of("甲", "甲")));
        run("把专栏「笔记」的文章按「甲」排序", "reorder_series", "笔记", Map.of("articles", List.of("甲")));
        assertEquals(before, series.detail(owner, id));
        assertOrder(id);
    }

    @Test void theOldConfirmationCannotBeReplayedAgainstTheNextSeries() {
        long a=series.create(owner,"旧专栏").id(), b=series.create(owner,"新专栏").id();
        run("删除专栏「旧专栏」","delete_series","旧专栏",Map.of());
        var failed=begin("确认删除");
        store.fail(owner,conversation,failed.requestId(),failed.lease(),"过期");
        run("删除专栏「新专栏」","delete_series","新专栏",Map.of());
        var retry=store.begin(owner,conversation,failed.requestId(),failed.text(),List.of(),"AUTO",null,null,failed.model());
        var work=new Work(owner,conversation,failed.requestId(),failed.text(),List.of(),List.of(),"AUTO",null,failed.model(),retry.lease());
        assertTrue(tools.confirm(work,previous));
        assertTrue(reply(work).contains("重新指定"));
        assertEquals(Set.of(a,b),Set.copyOf(series.owned(owner).stream().map(s -> s.id()).toList()));
    }

    @Test void distinguishQuotedNamesArticleNumbersAndSeriesReferences() {
        long a=series.create(owner,"实习").id(), b=series.create(owner,"实习面试").id();
        var first=draft("第二篇",null);
        var second=draft("第三篇",null);
        String ref="#"+first.id();
        var onlyFirst=Map.<String,Object>of("articles",List.of(ref));
        run("把文章 "+ref+" 加入专栏「实习面试」","set_article_series","实习",onlyFirst);
        run("把文章 "+ref+"、#"+second.id()+" 加入专栏「实习面试」","set_article_series","实习面试",onlyFirst);
        assertNull(membership(first.id()));
        run("把文章 "+ref+" 加入专栏「实习面试」","set_article_series","实习面试",onlyFirst);
        run("把文章 #"+second.id()+" 移出刚才的专栏","remove_series_articles","LAST",Map.of("articles",List.of("LAST")));
        assertEquals(b,membership(first.id()));
        run("查看专栏「实习面试」","read_series","实习面试",Map.of());
        run("把这个专栏改名为「实习合集」","rename_series","#"+b,Map.of("name","实习合集"));
        assertEquals("实习合集",series.detail(owner,b).name());
        run("删除专栏「实习合集」，保留所有文章","delete_series","#"+b,Map.of());
        assertTrue(previous.series().deletePending());
        var cancel=begin("取消");
        assertTrue(tools.confirm(cancel,previous));
        reply(cancel);
        run("删除专栏「实习合集」","delete_series","#"+a,Map.of());
        assertNull(previous.series());
        assertEquals("实习",series.detail(owner,a).name());
        draft("另一个",b);
        draft("最新",b);
        run("查看专栏「实习合集」","read_series","实习合集",Map.of());
        run("把专栏「实习合集」的文章「第二篇」移到第1位","move_series_article","实习合集",
                Map.of("article","第二篇","position","1"));
        assertEquals(first.id(),series.detail(owner,b).articles().get(0).id());
    }

    @Test void draftPublishingAndEditingOnlyUseTheServerResolvedSeries() {
        long a=series.create(owner,"写作").id(), b=series.create(owner,"面试").id();
        var draft=writer.apply(owner,"create_draft",Map.of("title","新文","bodyMarkdown","原文"),List.of(),Set.of(),a);
        assertEquals(a,membership(draft.id()));
        assertEquals("PRIVATE",draft.content().visibility());
        var post=writer.apply(owner,"publish_existing",Map.of("articleId",draft.id(),"version",draft.version()),List.of(),Set.of(),b);
        assertEquals(b,membership(post.id()));
        assertEquals("PUBLISHED",post.status());
        assertEquals("原文",post.content().bodyMarkdown());
        var updated=writer.apply(owner,"update_article_metadata",Map.of("articleId",post.id(),"version",post.version(),
                "title","改名"),List.of(),Set.of());
        assertEquals(b,membership(updated.id()));
        assertThrows(SiteException.class,()->writer.apply(owner,"update_article_metadata",Map.of("articleId",updated.id(),
                "version",updated.version(),"seriesId",a),List.of(),Set.of()));
        assertEquals(b,membership(post.id()));
        var direct=writer.apply(owner,"publish_article",Map.of("title","新文章","bodyMarkdown","正文"),List.of(),Set.of(),a);
        assertTrue(direct.published());
        assertEquals(a,membership(direct.id()));
    }

    @Test void expiredLeaseRollsBackSeriesMembershipAndReplyTogether() {
        var article = draft("简历", null);
        String text = "新建专栏「实习」并加入文章 #" + article.id();
        var work = begin(text);
        db.update("UPDATE studio_ai_turn SET expires_at=UTC_TIMESTAMP(6)-INTERVAL 1 SECOND WHERE conversation_id=?", conversation);
        var call = new SeriesIntent("create_series", "", text, Map.of("name", "实习", "articles", List.of("#" + article.id())));
        assertThrows(SiteException.class, () -> tools.run(work, call, previous));
        assertEquals(0, db.queryForObject("SELECT COUNT(*) FROM article_series WHERE owner_id=?", Integer.class, owner));
        assertNull(membership(article.id()));
        assertEquals(article.version(), db.queryForObject("SELECT version FROM article WHERE id=?", Integer.class, article.id()));
        assertTrue(store.recentCompleted(owner, conversation, 10).isEmpty());
    }
}
