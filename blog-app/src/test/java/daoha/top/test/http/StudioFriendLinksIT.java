package daoha.top.test.http;

import daoha.top.domain.friendlink.model.entity.FriendLink;
import daoha.top.domain.friendlink.service.FriendLinkService;
import daoha.top.domain.studioai.StudioAgent.FriendIntent;
import daoha.top.domain.studioai.StudioAgent.State;
import daoha.top.domain.studioai.StudioAiStore;
import daoha.top.domain.studioai.StudioFriendLinks;
import daoha.top.infrastructure.dao.IAdminUserDao;
import daoha.top.types.exception.SiteException;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import static org.junit.jupiter.api.Assertions.*;

/** 直接调用工具的业务入口，每轮通过真实站主、MySQL 会话和任务租约提交。 */
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT)
class StudioFriendLinksIT {
    @Autowired StudioFriendLinks tools;
    @Autowired FriendLinkService links;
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
        db.update("DELETE FROM friend_link WHERE owner_id=?",owner);
        db.update("DELETE FROM studio_ai_conversation WHERE owner_id=?",owner);
        author.close();
    }

    private StudioAiStore.Work begin(String text) {
        String key=UUID.randomUUID().toString();
        var turn=store.begin(owner,conversation,key,text,List.of(),"AUTO",null,null,"gpt-4o");
        return new StudioAiStore.Work(owner,conversation,key,text,List.of(),List.of(),"AUTO",null,turn.model(),turn.lease());
    }

    private String run(String text,String operation,String target,Map<String,Object> fields) {
        var work=begin(text);
        tools.run(work,new FriendIntent(operation,target,text,fields),previous);
        previous=store.agentState(owner,conversation,work.requestId());
        assertNull(previous.articleId());
        var history=store.history(owner,conversation);
        var message=history.get(history.size()-1);
        assertNull(message.articleSlug());
        return message.content();
    }

    @Test void changesUseCurrentConversationAndPreserveOmittedValues() {
        run("添加友链「来信」 https://example.org/one 先隐藏，排序 9","add_friend_link","",
                Map.of("name","来信","url","https://example.org/one","visible",false,"sortOrder",9));
        var first=links.ownedList(owner).get(0);
        assertEquals(first.id(),previous.friend().id());
        run("把刚才那条友链简介改为「笔记」","update_friend_link","LAST",Map.of("description","笔记"));
        var updated=links.ownedList(owner).get(0);
        assertEquals("笔记",updated.description());
        assertFalse(updated.visible());
        assertEquals(9,updated.sortOrder());
        assertEquals(first.version()+1,previous.friend().version());
        assertTrue(run("查看友链","list_friend_links","",Map.of()).contains("已隐藏"));
        run("删除友链 #"+first.id(),"delete_friend_link","#"+first.id(),Map.of());
        assertTrue(links.ownedList(owner).isEmpty());
    }

    @Test void duplicateNamesAndManualEditsDoNotSelectTheWrongSite() {
        var entry=links.create(owner,new FriendLink.Edit("远方","https://example.org/a","",0,true,null));
        run("查看友链","list_friend_links","",Map.of());
        links.replace(owner,entry.id(),new FriendLink.Edit("远方",entry.url(),"新版",2,false,entry.version()));
        assertTrue(run("删除刚才那条友链","delete_friend_link","LAST",Map.of()).contains("已变动"));
        links.create(owner,new FriendLink.Edit("远方","https://example.org/b","",3,true,null));
        assertTrue(run("删除友链「远方」","delete_friend_link","远方",Map.of()).contains("同名"));
        assertEquals(2,links.ownedList(owner).size());
    }

    @Test void rejectInventedDestinationNegatedDeleteAndUnrequestedDisclosure() {
        assertTrue(run("添加友链 A https://example.org/a","add_friend_link","",
                Map.of("name","A","url","https://example.org")).contains("完整网址"));
        var entry=links.create(owner,new FriendLink.Edit("来信","https://example.org/a","",0,false,null));
        run("不要删除友链「来信」","delete_friend_link","来信",Map.of());
        run("修改友链「来信」的排序为 8","update_friend_link","来信",Map.of("visible",true,"sortOrder",8));
        assertEquals(List.of(entry),links.ownedList(owner));
    }

    @Test void expiredTurnRollsBackBothLinkAndReply() {
        var work=begin("添加友链 A https://example.org");
        db.update("UPDATE studio_ai_turn SET expires_at=UTC_TIMESTAMP(6)-INTERVAL 1 SECOND WHERE conversation_id=?",conversation);
        var call=new FriendIntent("add_friend_link","","添加友链",Map.of("name","A","url","https://example.org"));
        assertThrows(SiteException.class,()->tools.run(work,call,previous));
        assertTrue(links.ownedList(owner).isEmpty());
        assertTrue(store.recentCompleted(owner,conversation,10).isEmpty());
    }
}
