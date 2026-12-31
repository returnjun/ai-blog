package daoha.top.test.http;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import daoha.top.domain.media.service.MediaLibraryService;
import daoha.top.domain.showcase.service.*;
import daoha.top.domain.studioai.StudioAgent.*;
import daoha.top.domain.studioai.StudioAiStore;
import daoha.top.domain.studioai.StudioAiStore.Work;
import daoha.top.domain.studioai.StudioShowcase;
import daoha.top.infrastructure.dao.IAdminUserDao;
import daoha.top.types.exception.SiteException;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.file.Path;
import java.time.Instant;
import java.util.*;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import static org.junit.jupiter.api.Assertions.*;

/** 真实会话、数据库、领域写入与访客 API。参数直接送入授权入口，验证即便意图有误也不能越权。 */
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT)
class StudioShowcaseIT {
    @TempDir static Path uploads;
    @DynamicPropertySource static void mediaStorage(DynamicPropertyRegistry registry) {
        registry.add("personal-site.upload-dir",()->uploads.toString());
    }
    @Autowired MediaLibraryService media;
    @Autowired StudioShowcase showcase;
    @Autowired ProjectService projects;
    @Autowired ToolEntryService tools;
    @Autowired StudioAiStore store;
    @Autowired IAdminUserDao admins;
    @Autowired TestRestTemplate http;
    @Autowired JdbcTemplate db;
    @Autowired ObjectMapper json;
    private AdminHttpFixture author;
    private long owner,conversation;
    private State previous;
    private final String slug="agent-"+UUID.randomUUID();

    @BeforeEach void start() {
        author=AdminHttpFixture.create(admins,http);
        owner=author.id();
        conversation=store.create(owner).id();
        previous=new State("",null,null,List.of(),List.of(),List.of());
    }
    @AfterEach void finish() {
        if (author!=null) try (var account=author) {
            db.update("DELETE FROM studio_ai_conversation WHERE owner_id=?",account.id());
            db.update("DELETE FROM project WHERE owner_id=?",account.id());
            db.update("DELETE FROM tool_catalog WHERE owner_id=?",account.id());
            db.update("DELETE FROM media_asset WHERE owner_id=?",account.id());
        }
    }
    private Work begin(String text) {
        String key=UUID.randomUUID().toString();
        var turn=store.begin(owner,conversation,key,text,List.of(),"AUTO",null,null,"gpt-4o");
        return new Work(owner,conversation,key,text,List.of(),List.of(),"AUTO",null,turn.model(),turn.lease());
    }
    private String reply(Work work) {
        previous=store.agentState(owner,conversation,work.requestId());
        assertNotNull(previous);
        var recent=store.recentCompleted(owner,conversation,2);
        assertEquals(work.requestId(),recent.get(1).requestId());
        return recent.get(1).content();
    }
    private String command(String text) {
        var work=begin(text);
        assertTrue(showcase.handleExplicit(work,previous),text);
        return reply(work);
    }
    private String run(String text,String op,String target,Map<String,Object> fields) {
        var work=begin(text);
        showcase.run(work,new ShowcaseIntent(op,target,text,fields),previous);
        return reply(work);
    }
    private void accept(String text) {
        assertTrue(text.contains("确认修改"),text);
        String result=command("确认修改");
        assertTrue(result.contains("已保存"),result);
    }
    private long draft(String label) {
        accept(command("新建"+label+"草稿，名称「测试」，网址标识「"+slug+"」。"));
        return previous.showcase().id();
    }

    @Test void partialProjectChangesKeepOtherValuesAndConfirmBeforePublication() throws Exception {
        long id=draft("作品");
        String target="作品 #"+id;
        assertTrue(command("列出我的所有作品。").contains(target));
        String preset=command("把"+target+" 的发布时间改为「2020-01-02 00:05:06.123456」。");
        assertTrue(preset.contains("2020-01-02 00:05:06.123456"),preset);
        assertNull(projects.owned(owner,id).draftPublishedAt());
        assertFalse(previous.modelJson().contains("publicationTime"));
        accept(preset);
        assertEquals(Instant.parse("2020-01-01T16:05:06.123456Z"),projects.owned(owner,id).draftPublishedAt());
        accept(command("清空"+target+" 的预设发布时间。"));
        assertNull(projects.owned(owner,id).draftPublishedAt());
        var changes=Map.<String,Object>of("summary","简短概述","techStack",List.of("Java","Vue"),"developmentStage","MAINTAINING",
                "repositoryUrl","https://example.org/source","demoUrl","https://example.org/demo",
                "bodyMarkdown","完整介绍","featuredRank",1,"sortOrder",7,"publicationTime","2020年3月4日下午3点20分");
        accept(run("更新这个作品，摘要「简短概述」，正文「完整介绍」，技术栈 Java、Vue，开发阶段维护中，源码 https://example.org/source，"
                +"演示 https://example.org/demo，精选排名1，展示顺序7，发布时间2020年3月4日下午3点20分","update_project","LAST",changes));
        var details=projects.owned(owner,id).details();
        assertEquals(List.of("Java","Vue"),details.techStack());
        assertEquals("完整介绍",details.bodyMarkdown());
        assertEquals(7,details.sortOrder());
        accept(command("发布"+target+"。"));
        assertEquals(Instant.parse("2020-03-04T07:20:00Z"),projects.owned(owner,id).publishedAt());
        accept(command("把"+target+" 的发布时间改为「2019-12-31T23:59:59.654321Z」。"));
        assertEquals(details,projects.owned(owner,id).details());
        var url="/api/v1/projects/"+slug;
        var data=http.getForObject(url,JsonNode.class).path("data");
        assertEquals("2019-12-31T23:59:59.654321Z",data.path("publishedAt").asText());
        assertEquals("2020-01-01T07:59:59.654321+08:00",json.readTree(store.readProject(owner,id,0)).path("publishedAt").asText());
        accept(command("下线"+target+"。"));
        assertEquals(404,http.getForEntity(url,JsonNode.class).getStatusCode().value());
        accept(command("把"+target+" 移入回收站。"));
        assertNotNull(projects.owned(owner,id).deletedAt());
        accept(command("从回收站恢复"+target+"。"));
        assertNull(projects.owned(owner,id).deletedAt());
        assertEquals("OFFLINE",projects.owned(owner,id).status());
    }

    @Test void catalogReadIsOwnerBoundAndToolChangesNeverSelectProjects() throws Exception {
        long id=draft("工具");
        String target="工具 #"+id;
        accept(command("把"+target+" 的名称改为「番茄专注钟」。"));
        accept(run("把工具「番茄专注钟」的入口改为 /tools/focus，说明改为「开始专注」，设为公开，展示顺序 5",
                "update_catalog_tool","番茄专注钟",Map.of("entryUrl","/tools/focus","description","开始专注","visibility","PUBLIC","sortOrder",5)));
        accept(command("发布"+target+"。"));
        var before=tools.owned(owner,id).details();
        assertEquals("PUBLIC",before.visibility());
        assertEquals("/tools/focus",before.entryUrl());
        accept(command("把"+target+" 的发布时间改为「2022-11-19 15:40」。"));
        assertEquals(before,tools.owned(owner,id).details());
        assertEquals(Instant.parse("2022-11-19T07:40:00Z"),tools.owned(owner,id).publishedAt());
        assertTrue(command("查看"+target+"。").contains("开始专注"));
        assertTrue(command("列出我的所有工具。").contains("番茄专注钟"));
        var result=json.readTree(store.searchCatalogTools(owner,"开始专注",1)).path("items").get(0);
        assertEquals(id,result.path("id").asLong());
        assertEquals("/tools/focus",result.path("entryUrl").asText());
        assertEquals("开始专注",json.readTree(store.readCatalogTool(owner,id,0)).path("bodyMarkdown").asText());
        try (var other=AdminHttpFixture.create(admins,http)) {
            assertThrows(SiteException.class,()->store.readCatalogTool(other.id(),id,0));
            assertTrue(json.readTree(store.searchCatalogTools(other.id(),"开始专注",1)).path("items").isEmpty());
            assertThrows(SiteException.class,()->tools.owned(other.id(),id));
        }
        assertTrue(run("把"+target+"的名称改为测试","update_project","#"+id,Map.of("name","测试")).contains("没有修改"));
        assertTrue(command("清空"+target+" 的预设发布时间。").contains("没有修改"));
        assertTrue(command("把"+target+" 的名称改为「改动」。").contains("确认修改"));
        assertTrue(command("取消").contains("已取消"));
        assertEquals(before,tools.owned(owner,id).details());
    }

    @Test void rejectsWrongTargetsInventedValuesNegativeIntentStaleVersionsAndFailedLease() {
        long id=draft("作品");
        String target="作品 #"+id;
        String request="把"+target+" 的名称改为「修改后」。";
        assertTrue(run(request,"update_project","#"+id,Map.of("name","无关名称")).contains("没有修改"));
        assertTrue(run(request,"update_project","#"+id+"0",Map.of("name","修改后")).contains("没有修改"));
        assertTrue(run("不要"+request,"update_project","#"+id,Map.of("name","修改后")).contains("没有修改"));
        assertTrue(run("把"+target+"的发布时间改成去年","update_project","#"+id,Map.of("publicationTime","2020-01-01 00:00")).contains("没有修改"));
        assertTrue(command("把"+target+" 的发布时间改为「2999-05-04 10:30」。").contains("没有修改"));
        assertTrue(command(request).contains("确认修改"));
        var current=projects.owned(owner,id);
        projects.update(owner,id,current.version(),current.details());
        assertTrue(command("确认修改").contains("已变化"));
        assertTrue(command(request).contains("确认修改"));
        var work=begin("确认修改");
        store.fail(owner,conversation,work.requestId(),work.lease());
        assertThrows(SiteException.class,()->showcase.handleExplicit(work,previous));
        assertEquals("测试",projects.owned(owner,id).details().name());
    }

    @Test void explicitChangesUseAllQuotedValuesVerbatimAsOneRevision() {
        long id=draft("工具");
        accept(command("把工具 #"+id+" 的名称改为「番茄专注钟」。"));
        var original=tools.owned(owner,id);
        var preview=command("帮我把工具口袋里的番茄专注钟改名为「专注一下」，再把说明改为「为自己留出安静的时间」。");
        assertEquals(original,tools.owned(owner,id));
        accept(preview);
        var result=tools.owned(owner,id);
        assertEquals("专注一下",result.details().name());
        assertEquals("为自己留出安静的时间",result.details().description());
        assertEquals(original.version()+1,result.version());
        assertEquals(original.details().slug(),result.details().slug());
        accept(command("把工具 #"+id+" 的说明改为「试试看，先专注。\n休息一下」，展示顺序改为「12」。"));
        var saved=tools.owned(owner,id).details();
        assertEquals(12,saved.sortOrder());
        assertEquals("试试看，先专注。\n休息一下",saved.description());
    }

    @Test void authoritativeDateComesFromTheOriginalRequestEvenWhenTheModelReformatsIt() {
        long id=draft("作品");
        String request="帮我把作品 #"+id+" 的发布时间改到2025年3月6日下午三点半，展示顺序改为 8，其他保持不变。";
        var work=begin(request);
        showcase.run(work,new ShowcaseIntent("update_project","#"+id,"作品的发布时间改为 2025-03-06 15:30",
                Map.of("publicationTime","2025-03-06T15:30:00Z","sortOrder",8)),previous);
        accept(reply(work));
        var entry=projects.owned(owner,id);
        assertEquals(Instant.parse("2025-03-06T07:30:00Z"),entry.draftPublishedAt());
        assertEquals(8,entry.details().sortOrder());
        assertTrue(run(request,"update_project","#"+id,Map.of("publicationTime","2025-03-06 15:30:00","summary","其他保持不变"))
                .contains("没有修改"));
        String ambiguous="把作品 #"+id+" 的发布时间改为2025-01-01 12:00或13:00。";
        assertTrue(run(ambiguous,"update_project","#"+id,Map.of("publicationTime","2025-01-01 12:00")).contains("没有修改"));
        long toolId=draft("工具");
        accept(command("把工具 #"+toolId+" 的名称改为「番茄专注钟」。"));
        var before=tools.owned(owner,toolId);
        work=begin("将工具口袋里「番茄专注钟」的发布时间调整到 2025-02-18 08:30:00，保留其余信息。");
        showcase.run(work,new ShowcaseIntent("update_catalog_tool","番茄专注钟","将番茄专注钟发布时间调整到2025-02-18T08:30:00",
                Map.of("publicationTime","2025-02-18T08:30:00+08:00")),previous);
        accept(reply(work));
        var after=tools.owned(owner,toolId);
        assertEquals(Instant.parse("2025-02-18T00:30:00Z"),after.draftPublishedAt());
        assertEquals(before.details(),after.details());
    }

    @Test void mediaIdsAreIndependentOfTargetIdsAndCrossOwnerReferencesCannotBeSaved() throws Exception {
        long project=draft("作品");
        long tool=draft("工具");
        var bytes=new ByteArrayOutputStream();
        assertTrue(ImageIO.write(new BufferedImage(3,3,BufferedImage.TYPE_INT_RGB),"png",bytes));
        long cover=media.upload(owner,"cover.png",new ByteArrayInputStream(bytes.toByteArray())).id();
        accept(command("把作品 #"+project+" 的封面改为媒体库 #"+cover+"。"));
        accept(command("把工具 #"+tool+" 的图标改为媒体库 #"+cover+"。"));
        assertEquals(cover,projects.owned(owner,project).details().coverMediaId());
        assertEquals(cover,tools.owned(owner,tool).details().iconMediaId());
        try (var other=AdminHttpFixture.create(admins,http)) {
            long foreign=media.upload(other.id(),"other.png",new ByteArrayInputStream(bytes.toByteArray())).id();
            try {
                assertTrue(command("把工具 #"+tool+" 的图标改为媒体库 #"+foreign+"。").contains("确认修改"));
                assertTrue(command("确认修改").contains("没有修改"));
                assertEquals(cover,tools.owned(owner,tool).details().iconMediaId());
            } finally {
                db.update("DELETE FROM media_asset WHERE owner_id=?",other.id());
            }
        }
        accept(command("清空作品 #"+project+" 的封面。"));
        accept(command("清空工具 #"+tool+" 的图标。"));
        assertNull(projects.owned(owner,project).details().coverMediaId());
        assertNull(tools.owned(owner,tool).details().iconMediaId());
    }
}
