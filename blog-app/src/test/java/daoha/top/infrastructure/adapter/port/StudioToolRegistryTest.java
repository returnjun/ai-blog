package daoha.top.infrastructure.adapter.port;

import com.alibaba.fastjson.JSONObject;
import daoha.top.domain.studioai.StudioAgent.*;
import daoha.top.domain.studioai.StudioAiModel.Unavailable;
import daoha.top.domain.studioai.StudioAiModel.FileInput;
import java.util.*;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class StudioToolRegistryTest {
    private final StudioToolRegistry registry=StudioToolRegistry.INSTANCE;
    private static final State EMPTY=new State("",null,null,List.of(),List.of(),List.of());

    private static List<String> names(List<Map<String,Object>> schemas) {
        return schemas.stream().map(StudioToolRegistry::name).toList();
    }
    private static JSONObject choice(String name) {
        return new JSONObject(Map.of("resource",name));
    }

    @Test void aGreetingCarriesNoReadOrWriteSchemasOnAnyProtocol() {
        assertEquals(List.of("route_request"),names(registry.new Routing("你好",EMPTY).tools()));
        var tools=registry.generate(Action.REPLY,List.of(),false).tools();
        assertEquals(List.of("load_tools"),names(tools));
        for (String protocol:List.of("OPENAI","ANTHROPIC","OLLAMA")) {
            var body=(Map<?,?>)StudioAiWire.payload(protocol,"gpt-4o",List.of(Map.of("role","user","content","你好")),tools,"auto");
            assertEquals(1,((List<?>)body.get("tools")).size());
            String encoded=body.get("tools").toString();
            assertTrue(encoded.contains("load_tools"));
            assertFalse(encoded.contains("search_media") || encoded.contains("create_album") || encoded.contains("publish_article"));
        }
    }

    @Test void showcaseRoutingSeparatesToolEntriesFromProjectsArticlesAndAssistantFunctions() {
        var project=registry.new Routing("把作品 #15 的发布时间改为「2024-12-28 12:34:56」。",EMPTY);
        assertEquals(List.of("route_request","update_project","load_tools"),names(project.tools()));
        assertThrows(Unavailable.class,()->project.discover(choice("update_catalog_tool")));
        assertInstanceOf(ShowcaseIntent.class,project.decode("update_project",new JSONObject(Map.of("target","#15"))));
        var tool=registry.new Routing("把工具 #2 的名称改为「新名称」。",EMPTY);
        assertEquals(List.of("route_request","update_catalog_tool","load_tools"),names(tool.tools()));
        assertThrows(Unavailable.class,()->tool.discover(choice("change_project_status")));
        var last=new State("",null,null,List.of(),List.of(),List.of(),null,null,null,null,
                new ShowcaseRef(false,2,1,"",Map.of()));
        assertTrue(names(registry.new Routing("把它的入口改成 /tools/focus",last).tools()).contains("update_catalog_tool"));
        assertTrue(names(registry.new Routing("下线番茄专注钟",EMPTY).tools()).contains("change_catalog_tool_status"));
        for (String phrase:List.of("助手目前有多少个工具可以使用？","给我写一篇关于工具调用的文章","把文章 #2 的标题改成「我的作品」")) {
            assertEquals(List.of("route_request"),names(registry.new Routing(phrase,last).tools()),phrase);
        }
        var read=names(registry.generate(Action.REPLY,List.of("工具目录"),false).tools());
        assertTrue(read.containsAll(List.of("search_catalog_tools","read_catalog_tool")));
        assertFalse(read.contains("update_catalog_tool"));
    }

    @Test void switchingToTheCatalogDropsEarlierManagementScopesEvenWithTheSameNumber() {
        var earlier=new State("",null,null,List.of(),List.of(),List.of(),new FriendRef(2,1),null,
                new SeriesRef(2,1,false),new AlbumRef(2,1,false,null));
        var route=registry.new Routing("删除工具 #2",earlier);
        assertEquals(List.of("route_request","change_catalog_tool_status","load_tools"),names(route.tools()));
        for (var outside:List.of("delete_friend_link","delete_series","delete_album","change_project_status"))
            assertThrows(Unavailable.class,()->route.discover(choice(outside)));
        assertNull(earlier.referenceHint("删除工具 #2"));
    }

    @Test void onlyPartialMaterialEnablesAttachmentReadsAndInstructionsStaySeparate() {
        var messages=new ArrayList<Object>();
        var scope=registry.generate(Action.REPLY,List.of("附件"),false);
        StudioAiModelClient.addUserInput(messages,scope,new FileInput("",false),"不要读取附件",List.of());
        assertFalse(names(scope.tools()).contains("read_attachment"));
        assertThrows(Unavailable.class,()->scope.discover(choice("附件")));
        assertEquals(1,messages.size());
        var full=registry.legacy(false,false);
        var large=new FileInput("[{\"text\":\""+"x".repeat(65536)+"\"}]",false);
        StudioAiModelClient.addUserInput(messages,full,large,"",List.of());
        assertTrue(((Map<?,?>)messages.get(1)).get("content").toString().endsWith(large.json()));
        assertFalse(((Map<?,?>)messages.get(2)).get("content").toString().isBlank());
        assertThrows(Unavailable.class,()->full.discover(choice("附件")));
        var partial=registry.generate(Action.REPLY,List.of(),false);
        StudioAiModelClient.addUserInput(messages,partial,new FileInput("[{\"nextOffset\":65536}]",true),"请阅读",List.of());
        assertTrue(names(partial.tools()).contains("read_attachment"));
        assertEquals("请阅读",((Map<?,?>)messages.get(4)).get("content"));
    }

    @Test void discoveryCanOnlyExpandCurrentLocalReadScope() {
        var scope=registry.generate(Action.REPLY,List.of("专栏","search_web","delete_album","草稿"),false);
        var initial=scope.tools();
        assertEquals(List.of("list_article_series","read_article_series","load_tools"),names(initial));
        for (String bad:List.of("联网","search_web","delete_series","友链","create_draft","publish_article","文章以外")) {
            assertThrows(Unavailable.class,()->scope.discover(choice(bad)));
        }
        scope.discover(choice("文章"));
        assertFalse(StudioToolRegistry.offered(initial,"read_article"));
        assertTrue(StudioToolRegistry.offered(scope.tools(),"read_article"));
        assertEquals(List.of("load_tools"),names(registry.generate(Action.REPLY,List.of(),false).tools()));
        assertThrows(Unavailable.class,()->scope.discover(choice("文章")));
        assertTrue(StudioToolRegistry.offered(registry.generate(Action.REPLY,List.of(),true).tools(),"search_web"));
    }

    @Test void writesAreExactlyTheOperationsGrantedByTheDomain() {
        for (Action action:Action.values()) {
            var scope=registry.generate(action,List.of(),false);
            var offered=names(scope.tools());
            for (Action candidate:Action.values()) for (String tool:candidate.operations())
                assertEquals(action.permits(tool),offered.contains(tool),action+" / "+tool);
            assertFalse(offered.contains("search_web") || offered.contains("delete_album") || offered.contains("prepare_article"));
        }
        assertTrue(names(registry.generate(Action.RESTORE,List.of(),false).tools()).contains("list_versions"));
        assertTrue(names(registry.generate(Action.INSERT_IMAGE,List.of(),false).tools()).contains("search_media"));
        assertEquals(List.of("prepare_article"),names(registry.preparedArticle()));
        assertFalse(names(registry.legacy(false,false).tools()).contains("publish_article"));
        assertFalse(names(registry.legacy(true,true).tools()).contains("update_article"));
    }

    @Test void managementDiscoveryIsScopedByOwnerRequestAndStopsAfterOneSelection() {
        var route=registry.new Routing("列出我的相册",EMPTY);
        assertEquals(List.of("route_request","list_albums","load_tools"),names(route.tools()));
        assertThrows(Unavailable.class,()->route.decode("delete_album",new JSONObject()));
        for (String outside:List.of("delete_series","update_friend_link","publish_article","search_web","文章"))
            assertThrows(Unavailable.class,()->route.discover(choice(outside)));
        route.discover(choice("read_album"));
        assertEquals(List.of("route_request","read_album"),names(route.tools()));
        assertThrows(Unavailable.class,()->route.discover(choice("delete_album")));
        assertInstanceOf(AlbumIntent.class,route.decode("read_album",new JSONObject(Map.of("target","#3"))));
        assertThrows(Unavailable.class,()->route.decode("list_albums",new JSONObject()));
        var series=registry.new Routing("新建专栏「旅行」",EMPTY);
        assertInstanceOf(SeriesIntent.class,series.decode("create_series",new JSONObject(Map.of("name","旅行"))));
        var friend=registry.new Routing("查看友链",EMPTY);
        assertInstanceOf(FriendIntent.class,friend.decode("list_friend_links",new JSONObject()));
    }

    @Test void unrecognisedPhrasingStillOffersOnlyThatTopicsReadEntryPoints() {
        assertEquals(List.of("route_request","list_friend_links","load_tools"),
                names(registry.new Routing("麻烦发我一份友链清单",EMPTY).tools()));
        assertEquals(List.of("route_request","list_albums","read_album","load_tools"),
                names(registry.new Routing("给相册「春天」提点建议",EMPTY).tools()));
        assertEquals(List.of("route_request","list_series","read_series","load_tools"),
                names(registry.new Routing("我的专栏情况",EMPTY).tools()));
    }

    @Test void onlyLegacyChatMayDiscoverProposalsAndNeverDirectPublishing() {
        var chat=registry.legacy(false,false);
        assertEquals(List.of("load_tools"),names(chat.tools()));
        chat.discover(choice("create_draft"));
        assertEquals(List.of("create_draft","load_tools"),names(chat.tools()));
        assertThrows(Unavailable.class,()->chat.discover(choice("publish_article")));
        assertThrows(Unavailable.class,()->registry.legacy(true,false).discover(choice("create_draft")));
        assertThrows(Unavailable.class,()->registry.generate(Action.REPLY,List.of(),false).discover(choice("create_draft")));
    }

    @Test void everyArticleAndLocalQuerySchemaIsReachableWithoutCrossGranting() {
        var scope=registry.generate(Action.REPLY,List.of(),false);
        for (var resource:registry.groups()) scope.discover(choice(resource));
        assertFalse(names(scope.tools()).contains("load_tools"));
        for (String name:names(scope.tools())) assertNotNull(registry.reader(name));
        assertTrue(registry.catalog().containsAll(names(scope.tools())));
        assertFalse(names(scope.tools()).contains("search_web"));
    }
}
