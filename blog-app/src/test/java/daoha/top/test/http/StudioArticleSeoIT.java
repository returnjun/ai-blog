package daoha.top.test.http;

import com.alibaba.fastjson.JSON;
import daoha.top.domain.content.model.entity.ManagedArticle;
import daoha.top.domain.content.model.valobj.ArticleContent;
import daoha.top.domain.content.model.valobj.ArticleSeo;
import daoha.top.domain.content.service.ArticleManagementService;
import daoha.top.domain.content.service.ArticleSeoService;
import daoha.top.domain.publication.model.valobj.PublicationAction;
import daoha.top.domain.studioai.StudioAgent.*;
import daoha.top.domain.studioai.StudioAiStore;
import daoha.top.domain.studioai.StudioArticleSeo;
import daoha.top.infrastructure.dao.IAdminUserDao;
import daoha.top.types.exception.SiteException;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import static org.junit.jupiter.api.Assertions.*;

/** 使用独立站主、真实文章、持久化会话和任务租约，通过 AI 工具的业务入口验证读写。 */
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT)
class StudioArticleSeoIT {
    @Autowired StudioArticleSeo tools;
    @Autowired ArticleManagementService articles;
    @Autowired ArticleSeoService seo;
    @Autowired StudioAiStore store;
    @Autowired IAdminUserDao admins;
    @Autowired TestRestTemplate http;
    @Autowired JdbcTemplate db;
    private AdminHttpFixture author;
    private long owner, conversation;
    private State previous;

    @BeforeEach void start() {
        author=AdminHttpFixture.create(admins,http);
        owner=author.id();
        conversation=store.create(owner).id();
        previous=new State("",null,null,List.of(),List.of(),List.of());
    }

    @AfterEach void clean() {
        db.update("DELETE FROM studio_ai_conversation WHERE owner_id=?",owner);
        db.update("DELETE FROM article WHERE owner_id=?",owner);
        author.close();
    }

    private ManagedArticle create(String type) {
        return articles.create(owner,new ArticleContent("seo-ai-"+UUID.randomUUID(),type,
                "第一封信",null,"这是正文",null,List.of(),"PUBLIC",null,null));
    }

    private StudioAiStore.Work begin(String text) {
        String key=UUID.randomUUID().toString();
        var turn=store.begin(owner,conversation,key,text,List.of(),"AUTO",null,null,"gpt-4o");
        return new StudioAiStore.Work(owner,conversation,key,text,List.of(),List.of(),"AUTO",null,turn.model(),turn.lease());
    }

    private Intent permission(StudioAiStore.Work work, long id, Action action) {
        return new Intent(action,"#"+id,"","","",false,false,false,work.text(),"","");
    }

    private void write(long id,String text,Action action,Map<String,Object> fields) {
        var read=tools.read(owner,id,true);
        var work=begin(text);
        tools.save(work,permission(work,id,action),read,previous,new Result("",action.operations().get(0),fields));
        previous=store.agentState(owner,conversation,work.requestId());
        assertEquals(id,previous.articleId());
        assertEquals(seo.get(owner,id).version(),previous.seoVersion());
        var history=store.history(owner,conversation);
        var reply=history.get(history.size()-1);
        assertNull(reply.articleSlug());
        assertTrue(reply.content().contains("SEO"));
    }

    @Test void auditThenChangePublishedArticleAndResetOnlyText() {
        var draft=create("TECH");
        var first=articles.transition(owner,draft.id(),draft.version(),PublicationAction.PUBLISH);
        long id=first.id();
        var audit=JSON.parseObject(tools.read(owner,id,true).json());
        assertTrue(audit.getBooleanValue("publiclyVisible"));
        assertFalse(audit.getJSONArray("checks").isEmpty());
        assertEquals(0,seo.get(owner,id).version());
        write(id,"修改 #"+id+" 的 SEO 标题、描述和封面替代文本",Action.SEO_EDIT,
                Map.of("title","第一封信的故事","description","来信","coverAlt","信封"));
        var view=JSON.parseObject(tools.read(owner,id,false).json());
        assertEquals("第一封信的故事",view.getJSONObject("seo").getString("title"));
        assertFalse(view.containsKey("checks"));
        write(id,"请禁止搜索引擎收录文章 #"+id,Action.SEO_EDIT,Map.of("noIndex",true));
        assertEquals(new ArticleSeo("第一封信的故事","来信","信封",true,2L),seo.get(owner,id));
        write(id,"请把文章 #"+id+" 的 SEO 文本恢复自动",Action.SEO_RESET,Map.of());
        assertEquals(new ArticleSeo("","","",true,3L),seo.get(owner,id));
        write(id,"允许搜索引擎收录文章 #"+id,Action.SEO_EDIT,Map.of("noIndex",false));
        assertTrue(seo.get(owner,id).automatic());
        assertEquals(first,articles.detail(owner,id));
    }

    @Test void independentPageKeepsUnmentionedValuesAndRemainsDraft() {
        var page=create("PAGE");
        long id=page.id();
        seo.save(owner,id,new ArticleSeo("原名","原描述","封面",true,0));
        write(id,"清空页面 #"+id+" 的 SEO 描述",Action.SEO_EDIT,Map.of("description",""));
        assertEquals(new ArticleSeo("原名","","封面",true,2),seo.get(owner,id));
        assertEquals(page,articles.detail(owner,id));
        try (var other=AdminHttpFixture.create(admins,http)) {
            assertThrows(SiteException.class,()->tools.read(other.id(),id,true));
        }
    }

    @Test void noImplicitIndexChangeNoPublicationAndNoPermissionFromQuotes() {
        var article=create("TECH");
        long id=article.id();
        var read=tools.read(owner,id,true);
        var work=begin("修改文章 #"+id+" 的 SEO 标题为「禁止搜索引擎收录」");
        var intent=permission(work,id,Action.SEO_EDIT);
        for (var fields:List.<Map<String,Object>>of(Map.of("noIndex",true), Map.of("noIndex","false"),
                Map.of("title","超".repeat(121)),Map.of("description","超".repeat(301)),Map.of("coverAlt","超".repeat(161)),
                Map.of("articleId",id+1),Map.of("bodyMarkdown","换掉原文"),Map.of("visibility","PRIVATE"),Map.of("title",""))) {
            assertThrows(SiteException.class,()->tools.save(work,intent,read,previous,new Result("","update_article_seo",fields)));
        }
        assertThrows(SiteException.class,()->tools.save(work,intent,read,previous,new Result("","reset_article_seo",Map.of())));
        assertEquals(0,seo.get(owner,id).version());
        assertEquals(article,articles.detail(owner,id));
    }

    @Test void concurrentManualSeoAndContentEditsRejectStaleWrites() {
        var article=create("LIFE");
        long id=article.id();
        var read=tools.read(owner,id,false);
        var work=begin("请优化文章 #"+id+" 的 SEO 描述");
        var intent=permission(work,id,Action.SEO_EDIT);
        var edit=new Result("","update_article_seo",Map.of("description","新描述"));
        var manual=seo.save(owner,id,new ArticleSeo("手动更新","","",false,0));
        assertThrows(SiteException.class,()->tools.save(work,intent,read,previous,edit));
        var fresh=tools.read(owner,id,false);
        previous=new State("",id,article.version(),List.of(),List.of(),List.of(),null,read.settings().version());
        assertThrows(SiteException.class,()->tools.save(work,intent,fresh,previous,edit));
        articles.save(owner,id,article.version(),article.content().withVisibility("PRIVATE"),false);
        var empty=new State("",null,null,List.of(),List.of(),List.of());
        assertThrows(SiteException.class,()->tools.save(work,intent,fresh,empty,edit));
        assertEquals(manual,seo.get(owner,id));
    }

    @Test void negationAndReadOnlyRequestsCannotChangeIndexing() {
        var article=create("TECH");
        long id=article.id();
        var read=tools.read(owner,id,true);
        var work=begin("请只检查文章 #"+id+" 的 SEO，不要禁止搜索引擎收录");
        var intent=permission(work,id,Action.SEO_EDIT);
        var edit=new Result("","update_article_seo",Map.of("noIndex",true));
        assertThrows(SiteException.class,()->tools.save(work,intent,read,previous,edit));
        assertTrue(seo.get(owner,id).automatic());
    }

    @Test void expiredLeaseRollsBackSeoAndMessageTogether() {
        var page=create("PAGE");
        long id=page.id();
        var work=begin("请修改 #"+id+" 的 SEO 标题");
        db.update("UPDATE studio_ai_turn SET expires_at=UTC_TIMESTAMP(6)-INTERVAL 1 SECOND WHERE conversation_id=?",conversation);
        var read=tools.read(owner,id,true);
        var edit=new Result("","update_article_seo",Map.of("title","新版"));
        assertThrows(SiteException.class,()->tools.save(work,permission(work,id,Action.SEO_EDIT),read,previous,edit));
        assertEquals(0,seo.get(owner,id).version());
        assertTrue(store.recentCompleted(owner,conversation,10).isEmpty());
    }
}
