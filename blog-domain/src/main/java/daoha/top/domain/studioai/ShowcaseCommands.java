package daoha.top.domain.studioai;

import daoha.top.domain.studioai.StudioAgent.ShowcaseIntent;
import java.util.*;
import java.util.regex.Pattern;

/** 与写作台的明确命令一一对应。完整匹配才直接提取，随后仍执行统一授权、预览、确认。 */
final class ShowcaseCommands {
    private static final Pattern CREATE=Pattern.compile("新建(作品|工具)草稿，名称「([^」]+)」，网址标识「([^」]+)」。?");
    private static final Pattern LIST=Pattern.compile("列出我的所有(作品|工具)。?");
    private static final Pattern ENTRY=Pattern.compile("(查看|把|清空|发布|下线|从回收站恢复)(作品|工具)\\s*(#[1-9]\\d{0,17})\\s*(.*?)。?",Pattern.DOTALL);
    private static final Map<String,String> KEYS=ShowcaseEdit.LABELS.entrySet().stream()
            .collect(java.util.stream.Collectors.toUnmodifiableMap(Map.Entry::getValue,Map.Entry::getKey));
    private static final String LABEL=String.join("|",KEYS.keySet());
    private static final Pattern EDIT=Pattern.compile(
            "(?:请)?(?:帮我)?(?:把|将)(作品(?:展柜)?|项目|工具(?:口袋|目录)?)(?:里|中)?(?:的)?\\s*"
            +"(#[1-9]\\d{0,17}|「[^」]+」|[^#「」，,。\\r\\n]{1,200}?)\\s*(?=的?(?:预设)?(?:"+LABEL+")|改名为|更名为)");
    private static final Pattern ASSIGN=Pattern.compile(
            "(?:的?(?:预设)?("+LABEL+")\\s*(?:改为|改成|设为|调整为)|改名为|更名为)\\s*"
            +"(?:「([^」]+)」|媒体库\\s*#([1-9]\\d{0,17}))");
    private static final Pattern NEXT=Pattern.compile("\\s*[,，]\\s*(?:然后|再|并)?(?:把|将)?\\s*");

    /** 逐项读取原句中的引号，保留标点和换行。仅当整句话都能解析时才交给领域层预览。 */
    private static ShowcaseIntent edit(String text) {
        var head=EDIT.matcher(text);
        if (!head.lookingAt()) return null;
        var target=head.group(2).strip();
        if (target.startsWith("「")) target=target.substring(1,target.length()-1);
        var changes=new LinkedHashMap<String,Object>();
        var assignment=ASSIGN.matcher(text);
        var separator=NEXT.matcher(text);
        int cursor=head.end();
        while (assignment.region(cursor,text.length()).lookingAt()) {
            String key=assignment.group(1)==null?"name":KEYS.get(assignment.group(1));
            String value=assignment.group(3)==null?assignment.group(2):assignment.group(3);
            if (assignment.group(3)!=null && !key.endsWith("MediaId")) return null;
            Object parsed="techStack".equals(key)?Arrays.asList(value.split("\\s*[,，、\\n]\\s*")):value;
            if (changes.putIfAbsent(key,parsed)!=null) return null;
            cursor=assignment.end();
            if (cursor==text.length() || cursor==text.length()-1 && text.endsWith("。"))
                return new ShowcaseIntent(head.group(1).startsWith("工具")?"update_catalog_tool":"update_project",target,text,changes);
            if (!separator.region(cursor,text.length()).lookingAt()) return null;
            cursor=separator.end();
        }
        return null;
    }
    static ShowcaseIntent literal(String request) {
        String text=request.strip();
        var list=LIST.matcher(text);
        if (list.matches()) return new ShowcaseIntent("作品".equals(list.group(1))?"list_projects":"list_catalog_tools","","",Map.of());
        var create=CREATE.matcher(text);
        if (create.matches()) return new ShowcaseIntent("作品".equals(create.group(1))?"create_project":"create_catalog_tool",
                "",text,Map.of("name",create.group(2),"slug",create.group(3)));
        var edit=edit(text);
        if (edit!=null) return edit;
        var m=ENTRY.matcher(text);
        if (!m.matches()) return null;
        String verb=m.group(1),kind="作品".equals(m.group(2))?"project":"catalog_tool",target=m.group(3),suffix=m.group(4);
        if (verb.equals("查看") && suffix.isEmpty()) return new ShowcaseIntent("view_"+kind,target,"",Map.of());
        String action=switch (verb+suffix) {
            case "发布" -> "PUBLISH"; case "下线" -> "OFFLINE";
            case "从回收站恢复" -> "RESTORE"; case "把移入回收站" -> "TRASH"; default -> null;
        };
        if (action!=null) return new ShowcaseIntent("change_"+kind+"_status",target,text,Map.of("action",action));
        if (!verb.equals("清空") || !suffix.startsWith("的")) return null;
        String key=KEYS.get(suffix.replaceFirst("^的(?:预设)?",""));
        return key==null?null:new ShowcaseIntent("update_"+kind,target,text,Map.of("clear",List.of(key)));
    }
}
