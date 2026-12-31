package daoha.top.domain.studioai;

import daoha.top.domain.showcase.model.entity.*;
import daoha.top.types.exception.SiteException;
import java.util.*;
import java.util.regex.Pattern;

/** 只保存待确认的差量。确认后重新读取指定版本并合并，未指定的值永远取自领域记录。 */
record ShowcaseEdit(Map<String,Object> fields) {
    static final Map<String,String> LABELS=Map.ofEntries(
            Map.entry("name","名称"),Map.entry("slug","网址标识"),Map.entry("summary","摘要"),
            Map.entry("bodyMarkdown","正文"),Map.entry("techStack","技术栈"),Map.entry("coverMediaId","封面"),
            Map.entry("repositoryUrl","源码地址"),Map.entry("demoUrl","演示地址"),Map.entry("developmentStage","开发阶段"),
            Map.entry("featuredRank","精选排名"),Map.entry("sortOrder","展示顺序"),Map.entry("description","说明"),
            Map.entry("entryUrl","工具入口"),Map.entry("iconMediaId","图标"),Map.entry("visibility","可见性"),
            Map.entry("publicationTime","发布时间"));
    static final Map<String,String> OPTIONS=Map.of("DEVELOPING","开发中","COMPLETED","已完成",
            "MAINTAINING","维护中","ARCHIVED","已归档","PUBLIC","公开","PRIVATE","私密");
    private static final Set<String> CLEARABLE=Set.of("summary","bodyMarkdown","techStack","coverMediaId","repositoryUrl",
            "demoUrl","featuredRank","description","iconMediaId","entryUrl","publicationTime");

    static Map<String,Object> values(ShowcaseEntry<?> item) {
        var map=new LinkedHashMap<String,Object>();
        if (item.details() instanceof Project p) {
            map.put("name",p.name()); map.put("slug",p.slug()); map.put("summary",p.summary());
            map.put("bodyMarkdown",p.bodyMarkdown()); map.put("techStack",p.techStack());
            map.put("developmentStage",p.developmentStage()); map.put("coverMediaId",p.coverMediaId());
            map.put("repositoryUrl",p.repositoryUrl()); map.put("demoUrl",p.demoUrl());
            map.put("featuredRank",p.featuredRank()); map.put("sortOrder",p.sortOrder());
        } else {
            var t=(ToolEntry)item.details();
            map.put("name",t.name()); map.put("slug",t.slug()); map.put("description",t.description());
            map.put("entryUrl",t.entryUrl()); map.put("iconMediaId",t.iconMediaId());
            map.put("visibility",t.visibility()); map.put("sortOrder",t.sortOrder());
        }
        return map;
    }
    private static SiteException invalid(String key) {
        return SiteException.invalid("请明确给出"+LABELS.getOrDefault(key,"有效字段")+"的新值，清空时请明确说明");
    }
    /** 一个请求可同时改多项，但不能仅凭通用的“修改”动词附带覆盖无关字段。 */
    private static boolean requested(String key,String instruction,boolean create) {
        if (instruction.contains(LABELS.get(key)) || instruction.contains(key)) return true;
        return switch (key) {
            case "name" -> create || instruction.matches("(?s).*?(名字|更名|改名|重命名|改叫|标题).*");
            case "slug" -> instruction.toLowerCase(Locale.ROOT).contains("slug") || instruction.contains("标识");
            case "summary","description" -> instruction.matches("(?s).*(简介|介绍|描述|说明|摘要).*");
            case "bodyMarkdown" -> instruction.matches("(?is).*(详情|内容|markdown).*");
            case "techStack" -> instruction.contains("技术");
            case "repositoryUrl" -> instruction.matches("(?is).*(源码|仓库|github).*");
            case "demoUrl" -> instruction.matches("(?is).*(演示|预览|demo).*");
            case "developmentStage" -> instruction.matches("(?s).*(阶段|开发中|维护中|已完成|已归档).*");
            case "featuredRank" -> instruction.contains("精选");
            case "sortOrder" -> instruction.matches("(?s).*(排序|顺序|次序|位置).*");
            case "visibility" -> instruction.matches("(?s).*(可见|公开|私密|PRIVATE|PUBLIC).*");
            case "entryUrl" -> instruction.matches("(?s).*(入口|链接|地址).*");
            case "publicationTime" -> instruction.matches("(?s).*(发布的?日期|发布的?时[刻间]|上线时间|预设时间|时间改|调整时间).*");
            default -> false;
        };
    }
    static Map<String,Object> checked(boolean project,ShowcaseEntry<?> current,Map<String,Object> input,String request) {
        var changes=new LinkedHashMap<String,Object>();
        String instruction=StudioArticleReference.maskQuotes(request);
        for (var field:input.entrySet()) {
            String key=field.getKey();
            if ("clear".equals(key)) continue;
            if (!LABELS.containsKey(key) || !requested(key,instruction,current==null)) throw invalid(key);
            if (key.equals("publicationTime")) {
                changes.put(key,ShowcaseTime.parse(request));
                continue;
            }
            Object value=field.getValue();
            if (key.equals("techStack") && value instanceof List<?> list && !list.isEmpty()
                    && list.stream().allMatch(v->v instanceof String tech && !tech.isBlank() && request.contains(tech))) {
                changes.put(key,List.copyOf(list));
                continue;
            }
            String raw=value instanceof String s?s.strip():value instanceof Number n?n.toString():"";
            if (raw.isBlank()) throw invalid(key);
            changes.put(key,switch (key) {
                case "sortOrder","featuredRank","coverMediaId","iconMediaId" -> {
                    boolean media=key.endsWith("MediaId");
                    if (!raw.matches(media?"[1-9]\\d{0,17}":"0|[1-9]\\d{0,9}") ||
                            !Pattern.compile((media?"(?:媒体库?|封面|图标)(?:编号|图片|素材|为|是|改为|换成|改成|设为|\\s|#|「)*":"(?<!\\d)")
                                    +raw+"(?!\\d)").matcher(request).find()
                            || !media && Long.parseLong(raw)>Integer.MAX_VALUE) throw invalid(key);
                    yield raw;
                }
                case "visibility","developmentStage" -> {
                    String option=OPTIONS.entrySet().stream().filter(e->e.getKey().equals(raw) || e.getValue().equals(raw))
                            .map(Map.Entry::getKey).findFirst().orElseThrow(()->invalid(key));
                    if (!request.contains(option) && !request.contains(OPTIONS.get(option))) throw invalid(key);
                    yield option;
                }
                default -> {
                    String exact=value.toString();
                    if (!request.contains(exact)) throw invalid(key);
                    yield exact;
                }
            });
        }
        if (input.containsKey("clear")) {
            if (!(input.get("clear") instanceof List<?> names) || !request.matches("(?s).*(清空|清除|移除|去掉|删除|取消|重置).*"))
                throw SiteException.invalid("要清空哪些字段？");
            for (Object name:names) {
                if (!(name instanceof String key) || !CLEARABLE.contains(key) || changes.containsKey(key)
                        || !requested(key,instruction,false))
                    throw invalid("clear");
                if (key.equals("publicationTime") && (current==null || !"DRAFT".equals(current.status())))
                    throw SiteException.invalid("只能清空草稿的预设发布时间");
                changes.put(key,"");
            }
        }
        if (current==null && !(changes.containsKey("name") && changes.containsKey("slug")))
            throw SiteException.invalid("新建草稿请明确给出名称和网址标识");
        if (changes.isEmpty()) throw SiteException.invalid("请说明要修改哪些字段");
        var merged=merge(current,changes);
        if (project) merged.project(); else merged.tool();
        return changes;
    }

    static ShowcaseEdit merge(ShowcaseEntry<?> current,Map<String,Object> changes) {
        Map<String,Object> map=current==null?new LinkedHashMap<>():values(current);
        map.putAll(changes);
        return new ShowcaseEdit(map);
    }
    private String text(String key) { return Objects.toString(fields.get(key),null); }
    private Integer rank(String key) { return fields.get(key)==null || text(key).isEmpty()?null:Integer.valueOf(text(key)); }
    private Long media(String key) { return fields.get(key)==null || text(key).isEmpty()?null:Long.valueOf(text(key)); }
    Project project() {
        if (!Collections.disjoint(fields.keySet(),Set.of("entryUrl","iconMediaId","description","visibility")))
            throw SiteException.invalid("作品不能使用工具字段");
        var stack=fields.get("techStack") instanceof List<?> list?list.stream().map(Object::toString).toList():List.<String>of();
        return new Project(text("name"),text("slug"),text("summary"),text("bodyMarkdown"),media("coverMediaId"),
                stack,text("repositoryUrl"),text("demoUrl"),text("developmentStage"),rank("featuredRank"),rank("sortOrder")).normalized();
    }
    ToolEntry tool() {
        if (!Set.of("name","slug","description","iconMediaId","entryUrl","visibility","sortOrder","publicationTime").containsAll(fields.keySet()))
            throw SiteException.invalid("工具不能使用作品字段");
        return new ToolEntry(text("name"),text("slug"),text("description"),media("iconMediaId"),
                text("entryUrl"),text("visibility"),rank("sortOrder")).normalized();
    }
}
