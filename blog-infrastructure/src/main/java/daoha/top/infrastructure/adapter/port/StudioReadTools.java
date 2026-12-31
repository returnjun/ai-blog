package daoha.top.infrastructure.adapter.port;

import java.util.*;
import static daoha.top.infrastructure.adapter.port.StudioAiModelClient.function;
import com.alibaba.fastjson.JSONObject;

/** 一处注册参数、归属与执行入口。查询仍走绑定站主与当前会话的 Tools。 */
final class StudioReadTools {
    private static final Map<String, Object> STRING = Map.of("type", "string");
    private static final Map<String, Object> INTEGER = Map.of("type", "integer");

    static void register(StudioToolRegistry registry) {
        registry.read("专栏",function("list_article_series", "按名称关键词查当前站主的专栏，query 为空时列出全部，含空专栏。每页 12 条，从 1 开始。",
                    Map.of("query", STRING, "page", INTEGER), List.of("query", "page")),
                (t,a)->t.listArticleSeries(query(a),page(a)));
        registry.read("专栏",function("read_article_series", "读取当前站主的专栏目录、全局顺序和公开状态，含草稿和回收站。每页 12 篇，从 1 开始。",
                    Map.of("seriesId", INTEGER, "page", INTEGER), List.of("seriesId", "page")),
                (t,a)->t.readArticleSeries(number(a,"seriesId",1),page(a)));
        registry.read("文章",function("search_articles", "搜索本站文章；query 为空时浏览列表，page 从 1 开始。",
                    Map.of("query", STRING, "page", INTEGER), List.of("query", "page")),
                (t,a)->t.searchArticles(query(a),page(a)));
        registry.read("文章",function("read_article", "读取文章正文一段；offset 初始为 0，后续用返回的偏移量。",
                    Map.of("articleId", INTEGER, "offset", INTEGER), List.of("articleId", "offset")),
                (t,a)->t.readArticle(number(a,"articleId",1),offset(a)));
        registry.read("SEO",function("read_article_seo", "读取站主的一篇文章或独立页面的搜索标题、描述、封面替代文本和 noIndex。",
                    Map.of("articleId", INTEGER), List.of("articleId")),
                (t,a)->t.readSeo(number(a,"articleId",1),false));
        registry.read("SEO",function("audit_article_seo", "只读检查文章或独立页面的 SEO 设置，结合原稿给出改进建议。",
                    Map.of("articleId", INTEGER), List.of("articleId")),
                (t,a)->t.readSeo(number(a,"articleId",1),true));
        registry.read("作品",function("search_projects", "搜索本站作品；query 为空时浏览作品，page 从 1 开始。",
                    Map.of("query", STRING, "page", INTEGER), List.of("query", "page")),
                (t,a)->t.searchProjects(query(a),page(a)));
        registry.read("作品",function("read_project", "读取作品详情一段；offset 初始为 0，后续用返回的偏移量。",
                    Map.of("projectId", INTEGER, "offset", INTEGER), List.of("projectId", "offset")),
                (t,a)->t.readProject(number(a,"projectId",1),offset(a)));
        registry.read("工具目录",function("search_catalog_tools", "搜索站主的工具口袋，query 为空时浏览列表，page 从 1 开始。",
                    Map.of("query", STRING, "page", INTEGER), List.of("query", "page")),
                (t,a)->t.searchCatalogTools(query(a),page(a)));
        registry.read("工具目录",function("read_catalog_tool", "读取站主的工具条目和说明一段，offset 初始为 0，后续使用返回的偏移量。",
                    Map.of("toolId", INTEGER, "offset", INTEGER), List.of("toolId", "offset")),
                (t,a)->t.readCatalogTool(number(a,"toolId",1),offset(a)));
        registry.read("会话历史",function("search_memory", "按关键词搜索当前会话的历史记录，返回匹配的消息编号和片段。page 从 1 开始。",
                    Map.of("query", STRING, "page", INTEGER), List.of("query", "page")),
                (t,a)->t.searchMemory(query(a),page(a)));
        registry.read("会话历史",function("read_memory", "核对 search_memory 命中消息的全文传 offset=该条 afterId。按页浏览初始为 0，继续传 nextAfter。",
                    Map.of("offset", INTEGER), List.of("offset")),
                (t,a)->t.readMemory(offset(a)));
        registry.read("媒体库",function("search_media","按文件名查站主媒体库中的图片，空字符串列出图片，每页12张，从1开始。",
                    Map.of("query",STRING,"page",INTEGER),List.of("query","page")),
                (t,a)->t.searchMedia(query(a),page(a)));
        registry.read("历史版本",function("list_versions","查历史版本，before 为可选的版本上界（不含），每页20条。",
                    Map.of("articleId",INTEGER,"before",INTEGER),List.of("articleId")),
                (t,a)->t.listVersions(number(a,"articleId",1),a.containsKey("before") ? Math.toIntExact(number(a,"before",0)) : null));
        registry.read("附件",function("read_attachment", "读取当前会话中的私有文件正文片段；首次 offset=0，继续时用 nextOffset。",
                    Map.of("fileId", INTEGER, "offset", INTEGER), List.of("fileId", "offset")),
                (t,a)->t.readAttachment(number(a,"fileId",1),offset(a)));
        registry.read("联网",function("search_web","查询本轮指定的公开词语，pictures 指定是否找图片。",
                Map.of("pictures",Map.of("type","boolean")),List.of("pictures")),
                (t,a)->t.searchWeb(Boolean.TRUE.equals(a.get("pictures"))));
    }

    private static int page(JSONObject args) { return Math.toIntExact(number(args,"page",1)); }
    private static int offset(JSONObject args) { return Math.toIntExact(number(args,"offset",0)); }
    private static String query(JSONObject args) {
        Object value = args.get("query");
        if (!(value instanceof String text) || text.length() > 200) throw new IllegalArgumentException();
        return text;
    }

    private static long number(JSONObject args, String field, long min) {
        Object value = args.get(field);
        if (!(value instanceof Number n)) throw new IllegalArgumentException();
        long number = Long.parseLong(n.toString());
        if (number < min) throw new IllegalArgumentException();
        return number;
    }
}
