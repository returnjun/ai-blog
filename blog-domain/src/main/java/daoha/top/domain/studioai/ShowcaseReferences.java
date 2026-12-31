package daoha.top.domain.studioai;

import daoha.top.domain.showcase.model.entity.ShowcaseEntry;
import daoha.top.domain.showcase.service.ShowcaseEditor;
import daoha.top.domain.studioai.StudioAgent.*;
import daoha.top.types.exception.SiteException;

import java.util.*;
import java.util.regex.Pattern;

/** 限定目录和本轮操作对象。工具口袋中的条目与助手可调用的工具分开识别。 */
record ShowcaseReferences(String text, State state, boolean project) {
    private static final Pattern PROJECT=Pattern.compile("作品|项目");
    private static final Pattern TOOL=Pattern.compile("工具口袋|工具目录|工具条目|站内工具|小工具|番茄专注钟|未来的一封信|"
            +"工具\\s*(?:#|编号|[1-9]|的?(?:名称|说明|图标|入口|发布时间|可见性))|"
            +"(?:^|把|将|该|这个|那[个款]|我的|所有|查看|下线|发布|恢复|新建|新增|改|删除|编辑|清空|列出|显示)工具(?!调用|注册|加载|能力|链|箱|集|函数|使用|权限|参数|模型|栏)");
    private static final Pattern OTHER=Pattern.compile("文章|博文|篇博客|专栏|相册|友链|博客\\s*#|(?:写|创作).{0,60}(?:博客|篇)");
    private static final Pattern AI=Pattern.compile("(?i)(?:AI|助手|模型|agent|你).{0,20}(?:哪些|多少|调用|可以用|能用|可用).{0,10}工具|工具(?:调用|注册|加载|能力)");
    private static final Pattern NUMBER=Pattern.compile("(?i)(?:作品(?:展柜)?|项目|工具(?:口袋|目录|条目)?)(?:的)?\\s*(?:编号|ID)?\\s*#?\\s*([1-9]\\d{0,17})(?!\\d)");
    private static final Pattern FOLLOW=Pattern.compile("它|该[项目条]|这个|那个|上一个|刚才|刚刚|此[项目条]|前一个|"
            +"^(?:再|请|把|帮我|给我|直接|然后|现在|继续|\\s)*(?:改|调整|设置|设为|更新|换|清空|取消|发布|恢复|下线|删除|移入|查看|看下|公开|私密|上架|下架|编辑|修改|名称|简介|排序|入口|封面|图标|可见性|#)");
    private static final Pattern BLOCK=Pattern.compile("不要|不准|不想|不需要|不用|不必|不允许|别改|别删|先别|请勿|不改|不删|不发布|禁止|假如|如果|假设|比如|示例|举例|能否|是否|怎么|如何|建议|只读|仅看|可以吗|[？]|[?吗][。！!\\s]*$");

    static boolean relevant(boolean project,String text,State state) {
        String subject=StudioArticleReference.unquoted(text);
        if (OTHER.matcher(subject).find() || AI.matcher(subject).find() || AlbumIntent.mentions(subject)
                || SeriesIntent.mentions(subject) || FriendIntent.mentionsLinks(subject)) return false;
        boolean projects=PROJECT.matcher(subject).find(),tools=TOOL.matcher(subject).find();
        if (projects || tools) return project?projects:tools;
        return state.showcase()!=null && state.showcase().project()==project && FOLLOW.matcher(subject).find();
    }

    /** 识别器有时会改写证据中的日期或空格。授权仅来自本轮原句，不能让改写后的摘录增减权限。 */
    void authorize(String keywords) {
        String direct=StudioArticleReference.maskQuotes(text);
        if (BLOCK.matcher(direct).find()
                || StudioArticleReference.adviceOnly(text)
                || !Pattern.compile(keywords).matcher(direct).find())
            throw SiteException.invalid("请直接说明要执行的操作和对象");
    }

    ShowcaseEntry<?> resolve(ShowcaseEditor<?> service,long owner,String target,boolean trash,boolean write) {
        var previous=state.showcase();
        var label=project?"作品":"工具";
        var subject=StudioArticleReference.unquoted(text);
        var number=NUMBER.matcher(subject);
        if (number.find()) {
            String id=number.group(1);
            if (number.group().startsWith("工具")==project || number.find() || !target.equals("#"+id) && !target.equals(id))
                throw SiteException.invalid("请每次明确指定一个"+label+"编号");
            return service.owned(owner,Long.parseLong(id));
        }
        if ("LAST".equals(target)) {
            if (previous==null || previous.id()==0 || previous.project()!=project || !FOLLOW.matcher(subject).find()
                    || subject.contains("#") || StudioArticleReference.subject(text).matches("(?s).*(?:工具|项目|作品)\\s*[「《“\"].*")
                    || subject.matches(".*(?:工具|项目|作品)\\s*[^的名称描述简介发布排封图入可链，,。！!\\s].*"))
                throw SiteException.invalid("请指明"+label+"原名称或编号");
            var item=service.owned(owner,previous.id());
            if (write && item.version()!=previous.version()) throw SiteException.conflict(label+"已变化，请重新查看");
            return item;
        }
        if (target.isBlank() || target.length()>200 || !StudioArticleReference.subject(text).contains(target))
            throw SiteException.invalid("请指明"+label+"原名称或编号");
        var matches=new ArrayList<ShowcaseEntry<?>>();
        for (int page=1;;page++) {
            var batch=service.listOwned(owner,trash,page,100);
            for (var entry:batch.items()) {
                var fields=ShowcaseEdit.values(entry);
                if (target.equalsIgnoreCase((String)fields.get("name")) || target.equalsIgnoreCase((String)fields.get("slug")))
                    matches.add(entry);
            }
            if (batch.total()<=page*100L || matches.size()>1) break;
        }
        if (matches.size()!=1) throw SiteException.invalid(matches.isEmpty()?"未找到该"+label+"，请核对名称或编号":
                "找到同名"+label+"，请用编号指定，如"+label+" #"+matches.get(0).id());
        return matches.get(0);
    }
}
