package daoha.top.domain.studioai;

import com.alibaba.fastjson.JSON;
import daoha.top.domain.content.model.entity.ManagedArticle;
import daoha.top.domain.content.model.valobj.ArticleSeo;
import daoha.top.domain.content.service.ArticleManagementService;
import daoha.top.domain.content.service.ArticleSeoService;
import daoha.top.domain.studioai.StudioAgent.*;
import daoha.top.domain.studioai.StudioAiStore.Work;
import daoha.top.types.exception.SiteException;
import java.util.*;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** SEO 读写与正文编辑隔离。模型只能填选定稿件的 SEO 字段，不能改正文、可见性或发布状态。 */
@Service
public class StudioArticleSeo {
    private static final Set<String> FIELDS = Set.of("title","description","coverAlt","noIndex");
    private static final Pattern SEO = Pattern.compile("(?i)SEO|noindex|搜索引擎|搜索(?:结果|标题|描述)|元描述|收录|封面(?:图)?(?:替代|alt)");
    private static final Pattern RESET = Pattern.compile("重置|清空|清除|恢复(?:为)?(?:自动|默认)|改(?:为|回|成)自动|还原|reset",Pattern.CASE_INSENSITIVE);
    private static final Pattern QUOTED = Pattern.compile("《[^》]*》|“[^”]*”|「[^」]*」|\"[^\"]*\"|'[^']*'|【[^】]*】");
    private static final Pattern READ_ONLY = Pattern.compile("仅供|(?:只|仅)(?:读|查|看|给建议|提建议|审|检|建议)|假如|假设|如果|举例|例如|是否|如何|能否|怎么|[?？]"
            +"|(?:不要|别|不必|不用|暂不|先不|无需|不)(?:再|去|帮我)?(?:改|修改|优化|更新|编辑|保存|写入|设置|启用|开启|关闭|取消|禁止|恢复|重置|清空|动)");
    private static final Pattern CHANGE = Pattern.compile("修改|优化|改成|改为|改一下|更改|改掉|换成|调整|替换|更新|补上|补充|填写|填入|加上|添加|设置|设为|编辑|保存|应用|采用|写入|写个|写一|生成|完善|执行|照做|提交|应用到");
    private static final Pattern INDEX_AMBIGUOUS = Pattern.compile("(?i)(?:不(?!允许)|不要|别|取消|并非|而非|不能|禁止)(?:再|去|帮我)?(?:禁止|拒绝|允许|恢复|启用|开启|打开|禁用|关闭|去掉|移除|取消|设置)|(?:标题|描述|文字|文本)\\s*(?:改为|写成|设为|设置为|为|[:：])\\s*[^，。；\\n]*?(?:收录|索引|noindex)");
    private static final Pattern DENY_INDEX = Pattern.compile(
            "(?i)(?:开启|启用|打开|设置为)\\s*noindex|noindex\\s*(?:=|设为|改为|设置为|为|[:：])\\s*true"
            +"|(?:禁止|不允许|阻止|不让|不要|不再|拒绝|不)(?:被)?(?:搜索引擎)?(?:对)?(?:这篇文章|此文|该页面|此页)?(?:收录|索引)");
    private static final Pattern ALLOW_INDEX = Pattern.compile(
            "(?i)(?:关闭|禁用|取消|去掉|移除)\\s*noindex|noindex\\s*(?:=|设为|改为|设置为|为|[:：])\\s*false"
            +"|(?<!不)(?:允许|恢复)(?:被)?(?:搜索引擎)?(?:对)?(?:这篇文章|此文|该页面|此页)?(?:收录|索引)");
    private final ArticleManagementService articles;
    private final ArticleSeoService seo;
    private final StudioAiConversationService conversations;

    public StudioArticleSeo(ArticleManagementService articles, ArticleSeoService seo, StudioAiConversationService conversations) {
        this.articles=articles;
        this.seo=seo;
        this.conversations=conversations;
    }

    public record Snapshot(long articleId, int version, ArticleSeo settings, String json) {}

    @Transactional(readOnly=true)
    public Snapshot read(long owner, long id, boolean audit) {
        ManagedArticle article=articles.detail(owner,id);
        article.requireEditable(false);
        ArticleSeo current=seo.get(owner,id);
        var content=article.content();
        var data=new LinkedHashMap<String,Object>();
        data.put("articleId",id);
        data.put("version",article.version());
        data.put("articleTitle",content.title());
        data.put("articleType",content.articleType());
        data.put("summary",Objects.toString(content.summary(),""));
        data.put("hasCover",content.coverMediaId()!=null);
        data.put("publiclyVisible",article.published() && content.publicWhenPublished());
        data.put("seoVersion",current.version());
        data.put("seo",Map.of("title",current.title(),"description",current.description(),
                "coverAlt",current.coverAlt(),"noIndex",current.noIndex()));
        if (audit) {
            var notes=new ArrayList<String>();
            if (!article.published() || !content.publicWhenPublished())
                notes.add("当前内容未公开，修改 SEO 不会公开文章。");
            if (current.noIndex()) notes.add("已要求搜索引擎不收录此页。");
            if (current.title().isBlank() && content.title().isBlank()) notes.add("缺少标题，建议补充明确的搜索标题。");
            if (current.description().isBlank() && data.get("summary").toString().isBlank())
                notes.add("未填写自定义描述和摘要，可补充概括主题的描述。");
            if (content.coverMediaId()!=null && current.coverAlt().isBlank())
                notes.add("封面没有专门的替代文本，可根据图片内容补充。");
            if (content.coverMediaId()==null && !current.coverAlt().isBlank())
                notes.add("当前未设置封面，替代文本暂不生效。");
            data.put("checks",notes);
        }
        return new Snapshot(id,article.version(),current,JSON.toJSONString(data));
    }

    static boolean mentionsSeo(String text) {
        return SEO.matcher(QUOTED.matcher(text).replaceAll(" ")).find();
    }

    /** 在模型调用前已读取并锁定逻辑目标，写入时还要核对两种版本和当前任务租约。 */
    @Transactional
    public void save(Work work, Intent intent, Snapshot read, State previous, Result call) {
        if (!"AUTO".equals(work.action()) || !intent.action().seo() || !intent.action().permits(call.operation())
                || intent.evidence().isBlank() || !work.text().contains(intent.evidence()))
            throw SiteException.invalid("请明确授权本次 SEO 修改");
        String request=QUOTED.matcher(work.text()).replaceAll(" ");
        boolean same=Objects.equals(previous.articleId(),read.articleId());
        boolean follow=intent.continuation() && mentionsSeo(previous.pending());
        if (READ_ONLY.matcher(request).find() || !mentionsSeo(request) && !(same && previous.seoVersion()!=null) && !follow)
            throw SiteException.invalid("请明确说明要修改的 SEO 设置");
        var fields=call.fields();
        var old=read.settings();
        if (same && (previous.stale(read.articleId(),read.version())
                || previous.seoVersion()!=null && previous.seoVersion()!=old.version()))
            throw SiteException.conflict("原稿或 SEO 设置已更新，请先重新读取");
        if (!FIELDS.containsAll(fields.keySet())) throw SiteException.invalid("SEO 工具参数无效");
        boolean reset=intent.action()==Action.SEO_RESET;
        boolean clear=RESET.matcher(request).find();
        if (!clear && !CHANGE.matcher(request).find() && !fields.containsKey("noIndex")
                && !(follow && CHANGE.matcher(previous.pending()).find() && !READ_ONLY.matcher(previous.pending()).find()))
            throw SiteException.invalid("请明确是否要保存 SEO 修改");
        if (reset && (!fields.isEmpty() || !clear || request.matches("(?is).*(?:标题|描述|替代|coveralt|description|title).*")))
            throw SiteException.invalid("请明确要恢复自动的 SEO 文本字段");
        if (!reset && fields.isEmpty()) throw SiteException.invalid("请说明要修改的 SEO 内容");
        boolean noIndex=old.noIndex();
        if (fields.containsKey("noIndex")) {
            if (!(fields.get("noIndex") instanceof Boolean selected)) throw SiteException.invalid("收录设置无效");
            boolean deny=DENY_INDEX.matcher(request).find();
            boolean allow=ALLOW_INDEX.matcher(request).find();
            if (deny==allow || deny!=selected || INDEX_AMBIGUOUS.matcher(request).find())
                throw SiteException.invalid("请明确说明要允许还是禁止搜索引擎收录");
            noIndex=selected;
        }
        var edit=new ArticleSeo(reset?"":text(fields,"title",old.title(),clear),
                reset?"":text(fields,"description",old.description(),clear),
                reset?"":text(fields,"coverAlt",old.coverAlt(),clear),noIndex,old.version());
        // SEO 服务先锁定站主名下的原稿，此后核正文版本。任一检查失败，SEO 与任务同时回滚。
        ArticleSeo saved=seo.save(work.owner(),read.articleId(),edit);
        var article=articles.detail(work.owner(),read.articleId());
        article.requireEditable(false);
        article.requireVersion(read.version());
        String text="已"+(reset?"将 SEO 文本恢复为自动":"更新 SEO 设置")+"（#"+article.id()+"）。"
                +"\n\n- 搜索标题 · "+display(saved.title())+"\n- 搜索描述 · "+display(saved.description())
                +"\n- 封面替代文本 · "+display(saved.coverAlt())+"\n- 搜索引擎收录 · "+(saved.noIndex()?"禁止":"允许")
                +(!article.published() || !article.content().publicWhenPublished()?"（当前未公开）":"");
        conversations.finish(work,text,null,new State("",article.id(),article.version(),List.of(),List.of(),List.of(),null,saved.version()));
    }

    private static String text(Map<String,Object> fields,String key,String fallback,boolean clear) {
        if (!fields.containsKey(key)) return fallback;
        if (!(fields.get(key) instanceof String value)) throw SiteException.invalid("请检查 SEO 文本");
        if (value.isBlank() && !clear) throw SiteException.invalid("清空 SEO 文本需要明确说明");
        return value.strip();
    }
    private static String display(String value) {
        return value.isBlank() ? "自动" : value.replaceAll("[\\r\\n\\[\\]<>]"," ");
    }
}
