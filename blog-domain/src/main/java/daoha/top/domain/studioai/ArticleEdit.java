package daoha.top.domain.studioai;

import daoha.top.domain.content.adapter.repository.IArticleHistory.Snapshot;
import daoha.top.domain.content.model.entity.ArticleCategory;
import daoha.top.domain.content.model.valobj.ArticleContent;
import daoha.top.types.exception.SiteException;
import java.time.*;
import java.util.*;

/** 每种操作只能改动指定字段。未指定的字段从原稿保留，不能由模型推断默认值。 */
public record ArticleEdit(String operation, Map<String,Object> fields) {
    private static final ZoneId SITE_ZONE = ZoneId.of("Asia/Shanghai");
    private static final Map<String,Set<String>> ALLOWED = Map.of(
        "create_draft", Set.of("title","summary","bodyMarkdown","tags","articleType","category","contentDate"),
        "update_article", Set.of("bodyMarkdown","findText","replaceWith","title","summary","tags","articleType",
                "category","contentDate","publishedDate","visibility"),
        "update_article_metadata", Set.of("title","summary","tags","articleType","category","contentDate","publishedDate"),
        "change_visibility", Set.of("visibility"),
        "insert_image", Set.of("mediaId","alt","afterText"),
        "restore_article", Set.of("restoreVersion")
    );
    public ArticleEdit {
        if (operation == null || !ALLOWED.containsKey(operation) || fields == null)
            throw SiteException.invalid("请选择有效的改稿操作");
        var allowed = ALLOWED.get(operation);
        for (var field : fields.keySet()) {
            if (allowed.contains(field)) continue;
            if (!"create_draft".equals(operation) && ("articleId".equals(field) || "version".equals(field))) continue;
            throw SiteException.invalid("本次操作包含不支持的字段");
        }
        fields = Collections.unmodifiableMap(new LinkedHashMap<>(fields));
    }

    public boolean creating() { return operation.equals("create_draft"); }
    public long articleId() { return articleId(fields); }
    public long imageId() { return number(fields.get("mediaId"),1,Long.MAX_VALUE); }
    public int version() { return version(fields); }
    public int restoreVersion() { return (int)number(fields.get("restoreVersion"),0,Integer.MAX_VALUE); }

    static long articleId(Map<String,Object> request) { return number(request.get("articleId"),1,Long.MAX_VALUE); }
    static int version(Map<String,Object> request) { return (int)number(request.get("version"),0,Integer.MAX_VALUE); }
    private static long number(Object value,int min,long max) {
        if (value instanceof Number n) {
            try {
                long v = Long.parseLong(n.toString());
                if (v >= min && v <= max) return v;
            } catch (NumberFormatException ignored) { }
        }
        throw SiteException.invalid("缺少有效的编号或版本，请重新读取文章或图片");
    }
    private String text(String key,String fallback) {
        if (!fields.containsKey(key)) return fallback;
        if (fields.get(key) instanceof String value) return value;
        throw SiteException.invalid("改稿的文字参数格式不正确");
    }
    private List<String> tags(List<String> original) {
        if (!fields.containsKey("tags")) return original;
        if (!(fields.get("tags") instanceof List<?> list) || list.size()>32
                || list.stream().anyMatch(t -> !(t instanceof String s) || s.length()>64))
            throw SiteException.invalid("标签最多 32 个，每个最多 64 字");
        return list.stream().map(String.class::cast).toList();
    }
    private Long category(Long original,List<ArticleCategory> categories) {
        String name=text("category",null);
        if (name==null) return original;
        if (name.isBlank()) return null;
        return categories.stream().filter(c -> c.name().equals(name.strip())).findFirst()
                .orElseThrow(() -> SiteException.invalid("没有这个分类，请从现有分类中选择")).id();
    }
    private static LocalDate day(String value) {
        try {
            LocalDate date=LocalDate.parse(value);
            if (date.getYear()>=1000 && date.getYear()<=9999) return date;
        } catch (DateTimeException ignored) { }
        throw SiteException.invalid("日期请按年-月-日填写");
    }
    private Instant publication(Instant current) {
        if (!fields.containsKey("publishedDate")) return current;
        if (current==null) throw SiteException.invalid("还没有发布时间，请改用记录日期");
        return publicationDay(fields.get("publishedDate"),current);
    }
    static Instant publicationDay(Object value,Instant current) {
        if (!(value instanceof String input)) throw SiteException.invalid("发布日期请按年-月-日填写");
        LocalDate date=day(input);
        ZonedDateTime now=ZonedDateTime.now(SITE_ZONE);
        if (date.isAfter(now.toLocalDate())) throw SiteException.invalid("对话不能直接预约，请到文章编辑页选择未来时间并点击「定时发布」");
        LocalTime time=current==null?now.toLocalTime():current.atZone(SITE_ZONE).toLocalTime();
        if (date.equals(now.toLocalDate()) && time.isAfter(now.toLocalTime())) time=now.toLocalTime();
        return date.atTime(time).atZone(SITE_ZONE).toInstant();
    }
    private int unique(String body,String fragment) {
        if (fragment==null || fragment.isBlank()) throw SiteException.invalid("请提供要定位的原文");
        int pos=body.indexOf(fragment);
        if (pos<0 || pos!=body.lastIndexOf(fragment)) throw SiteException.conflict("请用只出现一次的原文定位修改位置");
        return pos;
    }
    private String body(String original) {
        if ("insert_image".equals(operation)) {
            String anchor=text("afterText","");
            String alt=text("alt","配图").replaceAll("[\\[\\]\\\\\\r\\n]"," ");
            if (alt.length()>200) throw SiteException.invalid("图片说明最多 200 字");
            int pos=anchor.isBlank()?original.length():unique(original,anchor)+anchor.length();
            String image="!["+alt+"](/media/"+imageId()+"#image)";
            return original.substring(0,pos)+(pos>0?"\n\n":"")+image+(pos==original.length()?"":"\n\n")+original.substring(pos);
        }
        if (fields.containsKey("findText") || fields.containsKey("replaceWith")) {
            if (fields.containsKey("bodyMarkdown") || !fields.containsKey("replaceWith"))
                throw SiteException.invalid("局部替换需要原文和替换文字，不能同时提交全文");
            String find=text("findText",null);
            int pos=unique(original,find);
            return original.substring(0,pos)+text("replaceWith",null)+original.substring(pos+find.length());
        }
        return text("bodyMarkdown",original);
    }

    Snapshot propose(Snapshot previous,List<ArticleCategory> categories,Snapshot restore,boolean preserveVisibility) {
        if (restore!=null) {
            var c=restore.content();
            // 自动恢复只还原正文和元数据，不能借由旧的公开版本改变当前私密设置。
            String scope=preserveVisibility?previous.content().visibility():c.visibility();
            return new Snapshot(new ArticleContent(previous.content().slug(),c.articleType(),c.title(),c.summary(),
                    c.bodyMarkdown(),c.categoryId(),c.coverMediaId(),c.tags(),scope,c.contentDate(),
                    c.featuredRank()).validated(false),restore.publishedAt()==null?previous.publishedAt():restore.publishedAt());
        }
        var c=creating()?new ArticleContent(null,"TECH","",null,"",null,null,List.of(),"PRIVATE",null,null):previous.content();
        String date=text("contentDate",null);
        var result=new ArticleContent(c.slug(),text("articleType",c.articleType()),text("title",c.title()),
                text("summary",c.summary()),body(c.bodyMarkdown()),category(c.categoryId(),categories),c.coverMediaId(),
                tags(c.tags()),text("visibility",c.visibility()),date==null?c.contentDate():date.isBlank()?null:day(date),
                c.featuredRank()).validated(creating());
        if (result.title().isBlank() && (creating() || !c.title().isBlank())) throw SiteException.invalid("标题不能为空");
        if (result.bodyMarkdown().isBlank() && (creating() || !c.bodyMarkdown().isBlank())) throw SiteException.invalid("请保留文章正文");
        if (result.bodyMarkdown().length()>500_000) throw SiteException.invalid("稿件过长，请在编辑器中保存");
        if (result.bodyMarkdown().contains("/admin/ai/attachments/")) throw SiteException.invalid("不能将对话私有附件链接写入文章");
        return new Snapshot(result,publication(previous==null?null:previous.publishedAt()));
    }
}
