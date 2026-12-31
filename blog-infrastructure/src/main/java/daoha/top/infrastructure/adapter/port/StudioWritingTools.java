package daoha.top.infrastructure.adapter.port;

import java.util.*;
import static daoha.top.infrastructure.adapter.port.StudioAiModelClient.function;
import static daoha.top.infrastructure.adapter.port.StudioToolRegistry.PREPARE;

final class StudioWritingTools {
    private static final Map<String, Object> STRING = Map.of("type", "string");
    private static final Map<String, Object> INTEGER = Map.of("type", "integer");
    private static final Map<String,Object> TEXT=STRING, BOOL=Map.of("type","boolean");
    private static final Map<String, Object> ARTICLE_TOOL = function(PREPARE,
            "向写作台返回最终稿件。正文使用 Markdown，tags 是简短标签。",
            Map.of("title", Map.of("type", "string", "maxLength", 200),
                    "summary", Map.of("type", "string", "maxLength", 500), "bodyMarkdown", STRING,
                    "tags", Map.of("type", "array", "items", STRING, "maxItems", 32)),
            List.of("title", "summary", "bodyMarkdown", "tags"));

    private static final Map<String,Object> TAGS = Map.of("type","array","items",STRING,"maxItems",32);
    private static final Map<String,Object> SCOPE = Map.of("type","string","enum",List.of("PUBLIC","PRIVATE"));
    private static final Map<String,Object> TYPE = Map.of("type","string","enum",List.of("TECH","LIFE","DIARY","PAGE"));
    private static final Map<String,Object> METADATA = Map.of("title",STRING,"summary",STRING,"tags",TAGS,
            "articleType",TYPE,"contentDate",STRING,"publishedDate",STRING);
    static final List<Map<String,Object>> EDIT_TOOLS = List.of(
            function("create_draft","拟一篇新的私密草稿。",Map.of("title",STRING,"summary",STRING,"tags",TAGS,
                    "bodyMarkdown",STRING,"articleType",TYPE,"contentDate",STRING),
                    List.of("title","bodyMarkdown")),
            edit("update_article","修改原文，局部替换用唯一原文 findText 和 replaceWith，整篇改写用 bodyMarkdown。",
                    Map.of("bodyMarkdown",STRING,"findText",STRING,"replaceWith",STRING,"visibility",SCOPE),true),
            edit("update_article_metadata","只改标题、摘要、标签、类型、记录日期或发布日期。",Map.of(),true),
            edit("change_visibility","更改可见性。",Map.of("visibility",SCOPE),false,"visibility"),
            edit("insert_image","将媒体库图片插在唯一原文 afterText 之后，省略位置则追加到末尾。",
                    Map.of("mediaId",INTEGER,"afterText",STRING,"alt",STRING),false,"mediaId"),
            edit("restore_article","从历史版本恢复内容和属性。version 是当前版本，restoreVersion 是历史版本。",
                    Map.of("restoreVersion",INTEGER),false,"restoreVersion"));
    private static Map<String,Object> edit(String name,String description,Map<String,Object> fields,
                                           boolean metadata,String... mandatory) {
        var properties=new java.util.LinkedHashMap<String,Object>();
        properties.put("articleId",INTEGER);
        properties.put("version",INTEGER);
        if (metadata) properties.putAll(METADATA);
        properties.putAll(fields);
        var required=new ArrayList<>(List.of("articleId","version"));
        required.addAll(List.of(mandatory));
        return function(name,description,properties,required);
    }

    private static final Map<String,Object> ASK=function("ask_user","仅当缺少用户必须提供的事实、主题、原文或授权时提问。用户委托创作且已给主题时直接撰写。",
            Map.of("question",TEXT),List.of("question"));
    private static final Map<String,Object> NEW=function("publish_article","将新稿件立即公开发布。",
            Map.of("title",TEXT,"summary",TEXT,"tags",Map.of("type","array","items",TEXT),
                   "bodyMarkdown",TEXT,"articleType",Map.of("type","string","enum",List.of("TECH","LIFE","DIARY")),
                   "contentDate",TEXT,"publishedDate",TEXT), List.of("title","bodyMarkdown","articleType"));
    private static final Map<String,Object> EXISTING=function("publish_existing","将选定草稿或已下线文章直接公开，不重写内容。",
            Map.of("publishedDate",TEXT),List.of());
    private static final Map<String,Object> UPDATE_SEO=function("update_article_seo",
            "只改目标文章或页面的 SEO，省略字段会保留原值。收录开关必须获站主明示授权。",
            Map.of("title",Map.of("type","string","maxLength",120),
                   "description",Map.of("type","string","maxLength",300),
                   "coverAlt",Map.of("type","string","maxLength",160),"noIndex",BOOL),List.of());
    private static final Map<String,Object> RESET_SEO=function("reset_article_seo",
            "将当前稿件全部 SEO 文本恢复自动，保留 noIndex 和原稿。",Map.of(),List.of());

    static void register(StudioToolRegistry registry) {
        EDIT_TOOLS.forEach(tool->registry.write(tool,true));
        for (var tool : List.of(ARTICLE_TOOL,ASK,NEW,EXISTING,UPDATE_SEO,RESET_SEO)) registry.write(tool,false);
    }
}
