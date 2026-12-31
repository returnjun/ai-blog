package daoha.top.infrastructure.adapter.port;

import java.util.*;
import static daoha.top.infrastructure.adapter.port.StudioAiModelClient.function;
import daoha.top.domain.studioai.StudioAgent.*;
import daoha.top.infrastructure.adapter.port.StudioToolRegistry.Group;

/** 管理工具只能在识别站主本轮原话时选择，不对生成或读取外部资料阶段开放。 */
final class StudioManagementTools {
    private static final Map<String,Object> TEXT=Map.of("type","string");
    private static final Map<String,Object> BOOL=Map.of("type","boolean");
    private static final String SERIES_ROUTING="""
            专栏和文章类型相互独立。优先用一个专栏工具直接处理专栏事务，工具可一次处理明确点名的多篇文章。不允许删除文章。
            list_series 列全部专栏，read_series 读取某个专栏的完整目录。分析建议、询问能力用 route_request REPLY，生成阶段可查专栏。
            写操作必须有本轮站主的明确授权，evidence 原样摘录当前消息。否定、引述、假设、示例不能写入。信息不全用 route_request ASK。
            target 为专栏原名称（去除外层引号，保留名称中的“专栏”）、#编号或 LAST。代词或承接上文的同一专栏用 LAST，须有 state.series。
            name 是用户明确给出的新名称，不要自行命名。articles 是文章指代数组，逐条照抄用户给出的 #编号 或标题（去除书名号），不得把标题换算成编号。
            “这篇”“刚才写的文章”用 LAST 指 state.articleId。按位置调整时，article 可用原话“第2篇”“第一篇”“最后一篇”。专栏编号不能当作文章编号。
            新建专栏可同时用 articles 放入已有文章。将已有文章加入或转入某专栏只用 set_article_series，以目标专栏为 target。
            移出某些文章、变成普通博客只用 remove_series_articles，不是删除专栏。删除整个专栏用 delete_series，系统会单独核对。
            指定全体顺序用 reorder_series。移动一篇用 move_series_article，position 为从 1 开始的数字字符串、UP、DOWN 或 END。
            写新稿、发布、改正文同时指定专栏，必须只用 route_request，填写 seriesTarget，若同时明确新建则 createSeries=true。
            例如“在刚才的专栏写一篇面试复盘”用 DRAFT、seriesTarget=LAST。“把文章 #5 放入专栏 #2”用 set_article_series、target=#2、articles=["#5"]。
            仅在文章标题或正文中提到专栏时忽略专栏字段。没有指定就留空，绝不自动加入之前谈论的专栏。
            """;
    private static final Map<String,Object> ARTICLES=Map.of("type","array","items",TEXT,"minItems",1);
    private static Map<String,Object> seriesArticles(String operation,String purpose,boolean target) {
        return function(operation,purpose,Map.of("target",TEXT,"articles",ARTICLES,"evidence",TEXT),
                target?List.of("target","articles","evidence"):List.of("articles","evidence"));
    }

    private static final String FRIEND_ROUTING="""
            站主查询、管理首页友链时，直接调用一个 friend_link 专用工具，不要调用文章操作。每次只写一条。
            列出当前友链用 list_friend_links。写入只依据站主本轮明确指令，evidence 逐字摘录本轮授权原文。
            target 原样取当前消息中的原站名、原网址或 #编号。“刚才那条”“它”只有在 state.friend 存在时才用 LAST。
            名称和完整网址由站主提供。新增默认为展示，隐藏用 visible=false。编辑只填写要变更的字段，其他字段务必省略。
            只有明确删除才用 delete_friend_link，暂时不展示用 update_friend_link。缺必要信息或多条操作用 route_request 的 ASK 追问。
            对友链的举例、假设、讨论和否定用 route_request 的 REPLY，不允许写入。友链的编号与文章无关。
            """;
    private static final Map<String,Object> FRIEND_FIELDS=Map.of(
            "name",TEXT,"url",TEXT,"description",TEXT,"visible",BOOL,
            "sortOrder",Map.of("type","integer","minimum",0,"maximum",9999),"evidence",TEXT);
    private static Map<String,Object> updateFriendFields() {
        var fields=new LinkedHashMap<>(FRIEND_FIELDS);
        fields.put("target",TEXT);
        return fields;
    }


    private static final String ALBUM_ROUTING="""
            管理照片相册时使用相册工具。列表和详情分别用 list_albums、read_album。一次仅处理一个相册。
            用户明确要求才写入，evidence 原样摘录本轮授权。否定、引用、假设、举例或询问能力走 route_request REPLY。
            target 为原相册名、#编号或 LAST。仅当 state.album 存在且指代它时才用 LAST，不能把照片编号当相册编号。
            title、description、caption 必须照抄用户给出的原文，不含两侧引号。没要求的字段省略。默认私密，明确公开才用 PUBLIC。
            photo / photos 为 #媒体编号 或相册中的“第2张”“最后一张”。新建或添加时，本轮附图用 ["ATTACHED"]。勿将图片序号转为媒体编号。
            修改照片说明用 set_photo_caption，封面用 set_album_cover。改相册名称、简介、公开或私密用 update_album。一次只调用一个工具。
            全部顺序用 reorder_album_photos，移动一张用 move_album_photo。移出照片不删相册。删除相册、公开照片由系统确认。
            """;
    static void register(StudioToolRegistry registry) {
        Group series=new Group(SeriesIntent::relevant,SERIES_ROUTING,SeriesIntent::new);
        registry.query(series,"列|所有|全部|哪些|几个|多少|列表|list",
                function("list_series","列出本人的所有专栏，包括空专栏。",Map.of(),List.of()));
        registry.query(series,"查看|看看|查询|目录|有哪些文章|内容|详情|分析|建议|read",
                function("read_series","查看某专栏内的文章、状态与排列顺序。",Map.of("target",TEXT),List.of("target")));
        registry.command(series,"新建|创建|建个|建一|建专栏|新开|开个|create",
                function("create_series","新建专栏，可同时放入已有文章。",Map.of("name",TEXT,"articles",ARTICLES,"evidence",TEXT),List.of("name","evidence")));
        registry.command(series,"改名|重命名|名称|改成|改叫|rename",
                function("rename_series","重命名一个已有专栏。",Map.of("target",TEXT,"name",TEXT,"evidence",TEXT),List.of("target","name","evidence")));
        registry.command(series,"删|解散|取消专栏|delete",
                function("delete_series","提出删除专栏，保留全部文章，等待站主确认。",Map.of("target",TEXT,"evidence",TEXT),List.of("target","evidence")));
        registry.command(series,"加入|转入|放入|放到|归入|加到|添加|移入|移到.+专栏|add",
                seriesArticles("set_article_series","把指定文章加入或转入目标专栏。",true));
        registry.command(series,"移出|移除|撤出|解除|普通|拿出|remove",
                seriesArticles("remove_series_articles","仅解除指定文章的归属，未说专栏时可省略 target。",false));
        registry.command(series,"重排|排序|排列|按.+顺序|reorder",
                seriesArticles("reorder_series","按照用户给出的全部文章顺序重排。",true));
        registry.command(series,"移动|移到|放到第|上移|下移|置顶|置底|调到|move",
                function("move_series_article","移动专栏中一篇文章，position 为数字字符串或 UP、DOWN、END。",
                        Map.of("target",TEXT,"article",TEXT,"position",TEXT,"evidence",TEXT),List.of("target","article","position","evidence")));
        Group friend=new Group(FriendIntent::relevant,FRIEND_ROUTING,FriendIntent::new);
        registry.query(friend,"列|看|查|哪些|几个|多少|所有|全部|list",
                function("list_friend_links","列出我的全部友链，含隐藏的网站。",Map.of(),List.of()));
        registry.command(friend,"添加|新增|加个|加一|新建|增加|add|https?://",
                function("add_friend_link","添加一个新友链，使用站主给出的完整网址。",FRIEND_FIELDS,List.of("name","url","evidence")));
        registry.command(friend,"改|更新|调整|排序|隐藏|显示|展示|公开|恢复|可见|update",
                function("update_friend_link","修改选定的友链，包括排序、隐藏或显示。仅传要修改的属性。",
                        updateFriendFields(),List.of("target","evidence")));
        registry.command(friend,"删|移除|去掉|delete",
                function("delete_friend_link","删除指定的一条友链。",Map.of("target",TEXT,"evidence",TEXT),List.of("target","evidence")));
        registerAlbums(registry);
        StudioShowcaseTools.register(registry,true);
        StudioShowcaseTools.register(registry,false);
    }
    private static void registerAlbums(StudioToolRegistry registry) {
        Group album=new Group(AlbumIntent::relevant,ALBUM_ROUTING,AlbumIntent::new);
        var visibility=Map.of("type","string","enum",List.of("PRIVATE","PUBLIC"));
        var photos=Map.of("type","array","items",TEXT,"minItems",1,"maxItems",300);
        registry.query(album,"列|所有|全部|哪些|几个|多少|list",
                function("list_albums","列出本人所有相册，包括私密相册。",Map.of(),List.of()));
        registry.query(album,"看|查|详情|照片和|目录|内容|read",
                function("read_album","查看指定相册的详情和有序照片。",Map.of("target",TEXT),List.of("target")));
        registry.command(album,"新建|创建|建个|建一|建相册|新增|开设|开个|create",function("create_album","新建相册，可同时添加照片。",
                Map.of("title",TEXT,"description",TEXT,"visibility",visibility,"photos",photos,"evidence",TEXT),List.of("title","evidence")));
        registry.command(album,"改名|名称|命名|标题|简介|描述|公开|私密|可见|隐藏|update|rename",
                function("update_album","仅修改已有相册的名称、简介或可见性。",
                        Map.of("target",TEXT,"title",TEXT,"description",TEXT,"visibility",visibility,"evidence",TEXT),List.of("target","evidence")));
        registry.command(album,"删|解散|delete",function("delete_album","请求删除整个相册，保留原图。",
                Map.of("target",TEXT,"evidence",TEXT),List.of("target","evidence")));
        var multiple=Map.<String,Object>of("target",TEXT,"photos",photos,"evidence",TEXT);
        var required=List.of("target","photos","evidence");
        registry.command(album,"添加|加入|加到|放入|放到|上传|add",
                function("add_album_photos","将媒体库照片或本轮附图加入已有相册。",multiple,required));
        registry.command(album,"移出|移除|去掉|删.+[张片图]|remove",
                function("remove_album_photos","移出指定照片，保留原图。",multiple,required));
        registry.command(album,"重排|排序|排列|按.+顺序|reorder",
                function("reorder_album_photos","按给定的全部照片顺序重排。",multiple,required));
        registry.command(album,"移动|移到|上移|下移|置顶|置底|调到|move",
                function("move_album_photo","移动一张照片，position 为从 1 开始的数字字符串、UP、DOWN 或 END。",
                        Map.of("target",TEXT,"photo",TEXT,"position",TEXT,"evidence",TEXT),List.of("target","photo","position","evidence")));
        registry.command(album,"封面|cover",function("set_album_cover","将选中的照片设为封面。",
                Map.of("target",TEXT,"photo",TEXT,"evidence",TEXT),List.of("target","photo","evidence")));
        registry.command(album,"说明|注释|配文|备注|文字|caption",function("set_photo_caption","为一张照片设置说明。",
                Map.of("target",TEXT,"photo",TEXT,"caption",TEXT,"evidence",TEXT),List.of("target","photo","caption","evidence")));
    }
}
