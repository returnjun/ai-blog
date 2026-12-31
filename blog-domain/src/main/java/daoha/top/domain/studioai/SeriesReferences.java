package daoha.top.domain.studioai;

import daoha.top.domain.content.model.entity.ArticleSeries;
import daoha.top.domain.content.model.entity.ManagedArticle;
import daoha.top.domain.content.model.valobj.ArticleManagementFilter;
import daoha.top.domain.content.service.ArticleManagementService;
import daoha.top.domain.content.service.ArticleSeriesService;
import daoha.top.domain.studioai.StudioAgent.State;
import daoha.top.types.exception.SiteException;

import java.util.*;
import java.util.regex.Pattern;

/** 只在站主原话、当前会话已核实的指代和本人的数据中解析对象。模型没有提供版本或替换目标的权限。 */
final class SeriesReferences {
    private final long owner;
    private final String source;
    private final State previous;
    private final ArticleSeriesService series;
    private final ArticleManagementService articles;

    SeriesReferences(long owner, String source, State previous, ArticleSeriesService series, ArticleManagementService articles) {
        this.owner=owner;
        this.source=source;
        this.previous=previous;
        this.series=series;
        this.articles=articles;
    }

    private static final Pattern QUOTED=Pattern.compile("《[^》]*》|“[^”]*”|「[^」]*」|\"[^\"]*\"");
    private static final Pattern NEGATED=Pattern.compile(
            "不要|不想|不用|不能|不可|不准|别(?:再|帮我|给我)?(?:创|新|建|改|删|移|调|排|加|放|转|动|把|将)|禁止|取消(?!归属)|能否|是否|如果|假如|假设|如何|怎么|举例|示例|只[是要]?(?:看|想问|建议)|[?？]");
    private static final Pattern INDEX=Pattern.compile("第\\s*([零一二三四五六七八九十两0-9]+)\\s*(?:篇|位|个|条|名)?");
    private static final Pattern ARTICLE_LAST=Pattern.compile("刚写|刚发|刚保存|上篇|这篇|那篇|上一篇|上面那篇|该文|刚才的?文章");
    private static final Pattern SERIES_LAST=Pattern.compile("(?:刚才|刚刚|这个|上个|上一个|那个|当前|该|这|那)(?:建好|创建|新建|改名)?的?(?:这个)?(?:专栏|系列)|它");
    private static final Pattern ARTICLE_NUMBER=Pattern.compile("#[1-9][0-9]*");
    private static final Pattern SERIES_NAME=Pattern.compile("(?:专栏|系列)\\s*[「“《\"]([^」”》\"]+)[」”》\"]|[「“《\"]([^」”》\"]+)[」”》\"]\\s*(?:专栏|系列)");
    private static final Pattern SERIES_NUMBER=Pattern.compile("(?:专栏|專欄|系列)\\s*(?:编号|ID)?\\s*#\\s*([1-9][0-9]*)",Pattern.CASE_INSENSITIVE);

    static void requireCommand(String text, String evidence, String verb) {
        String outside=QUOTED.matcher(text).replaceAll(" ");
        if (evidence.isBlank() || !text.contains(evidence) || NEGATED.matcher(outside).find()
                || !Pattern.compile(verb,Pattern.CASE_INSENSITIVE).matcher(outside).find())
            throw SiteException.invalid("请明确说明本次要执行的专栏操作");
    }

    String suppliedName(Object value) {
        String name=ArticleSeries.normalizeName(value instanceof String s ? s : null);
        if (!literal(name)) throw SiteException.invalid("请给出完整的专栏名称");
        return name;
    }

    private boolean quoted(String value) {
        return QUOTED.matcher(source).results().anyMatch(m -> m.group().substring(1,m.group().length()-1).equals(value));
    }

    private boolean literal(String value) {
        return quoted(value) || QUOTED.matcher(source).replaceAll(" ").contains(value);
    }

    boolean requestsAssignment() {
        String plain=QUOTED.matcher(source).replaceAll(" ");
        return StudioAgent.SeriesIntent.mentions(plain) &&
                plain.matches("(?s).*(?:在|给|为|投稿|投到|属于|写进|写到|"+StudioSeries.ADD+").*") &&
                !plain.matches("(?s).*(?:不要|不用|别|不)(?:把.*)?(?:加入|放入|归入|选择|放到|加到|放在).*");
    }

    private String articleText() { return SERIES_NUMBER.matcher(source).replaceAll(" "); }

    void requireComplete(List<String> tokens) {
        String text=articleText();
        var explicit=ARTICLE_NUMBER.matcher(QUOTED.matcher(text).replaceAll(" ")).results().map(m -> m.group()).toList();
        var titles=Pattern.compile("《([^》]+)》").matcher(SERIES_NAME.matcher(text).replaceAll(" ")).results().map(m -> m.group(1)).toList();
        if (!tokens.containsAll(explicit) || !tokens.containsAll(titles))
            throw SiteException.invalid("未能完整匹配全部文章，请逐篇给出文章 #编号");
    }

    private static Long number(String ref, String text) {
        if (!ref.matches("#[1-9][0-9]*")) return null;
        if (!Pattern.compile(Pattern.quote(ref)+"(?![0-9])").matcher(QUOTED.matcher(text).replaceAll(" ")).find())
            throw SiteException.invalid("请在消息中写明准确的 #编号");
        return ArticleSeries.parseId(ref.substring(1));
    }

    // 从站主原话取得允许的目标集合，再核对模型提交的名称、编号或代词是否指向同一条真实记录。
    // 比如用户说「实习面试」，模型从上一条回复得出 #12，只有本人目录中的对应关系一致时才接受。
    ArticleSeries.Detail resolve(String target, boolean writing) {
        String plain=QUOTED.matcher(source).replaceAll(" ");
        var prior=previous.series();
        var names=SERIES_NAME.matcher(source).results().map(m -> m.group(1)!=null?m.group(1):m.group(2)).toList();
        var ids=SERIES_NUMBER.matcher(plain).results().map(m -> m.group(1)).toList();
        boolean implicit=names.isEmpty() && ids.isEmpty() && prior!=null && SERIES_LAST.matcher(plain).find();
        var matches=series.owned(owner).stream().filter(s -> {
            String id=Long.toString(s.id());
            boolean previousTarget=prior!=null && prior.id()==s.id();
            boolean specified;
            if (!names.isEmpty() || !ids.isEmpty()) specified=names.contains(s.name()) || ids.contains(id);
            else if (implicit) specified=previousTarget;
            else specified=literal(s.name()) || onlySeriesNumber(id,plain);
            if (!specified) return false;
            return target.equals(s.name()) || target.equals("#"+id)
                    || (previousTarget && ("LAST".equals(target) || SERIES_LAST.matcher(target).matches()));
        }).toList();
        if (matches.size()!=1) throw SiteException.invalid("请核对专栏完整名称或专栏 #编号");
        var selected=matches.get(0);
        var detail=series.detail(owner,selected.id());
        if (!detail.name().equals(selected.name())) throw SiteException.conflict("专栏名称已变动，请重新查看");
        if (writing) checkVersion(detail);
        return detail;
    }

    private static boolean onlySeriesNumber(String id,String plain) {
        var numbers=ARTICLE_NUMBER.matcher(plain).results().map(m -> m.group()).toList();
        return numbers.equals(List.of("#"+id)) && !plain.matches("(?s).*(?:文章|草稿|博客|原稿)\\s*#.*");
    }

    void checkVersion(ArticleSeries.Detail detail) {
        var ref=previous.series();
        if (ref!=null && ref.id()==detail.id()) detail.requireVersion(Long.toString(ref.version()));
    }

    List<String> tokens(Object entries) {
        if (!(entries instanceof List<?> values) || values.isEmpty())
            throw SiteException.invalid("请给出文章的标题或 #编号");
        return values.stream().map(SeriesReferences::token).toList();
    }

    static String token(Object value) {
        if (value instanceof String text && !text.isBlank()) return text.strip();
        throw SiteException.invalid("请指定文章的标题或 #编号");
    }

    private Long articleId(String ref) {
        if ("LAST".equals(ref) && !source.contains("《LAST》")) {
            if (previous.articleId()==null || !ARTICLE_LAST.matcher(source).find()
                    || ARTICLE_NUMBER.matcher(QUOTED.matcher(articleText()).replaceAll(" ")).find() || source.contains("《"))
                throw SiteException.invalid("请告诉我要操作哪篇文章");
            return previous.articleId();
        }
        var id=number(ref,articleText());
        if (id==null && !literal(ref)) throw SiteException.invalid("请在消息中写明文章标题");
        return id;
    }

    ManagedArticle article(String ref) {
        var id=articleId(ref);
        if (id==null) {
            var found=articles.list(owner,ArticleManagementFilter.from(false,null,null,null,ref),1,20);
            var matches=found.items().stream().filter(a -> ref.equals(a.content().title())).toList();
            if (found.total()>found.items().size() || matches.size()!=1)
                throw SiteException.invalid("无法唯一确定这篇文章，请使用完整标题或文章 #编号");
            id=matches.get(0).id();
        }
        var article=articles.detail(owner,id);
        if (previous.stale(id,article.version())) throw SiteException.conflict("文章已变化，请先查看最新原稿");
        return article;
    }

    long member(ArticleSeries.Detail current, String ref) {
        var entries=current.articles();
        if (source.contains(ref) && !quoted(ref)) {
            var ordinal=INDEX.matcher(ref);
            int index=ordinal.matches()?index(ordinal.group(1)):"最后一篇".equals(ref)?entries.size():-1;
            if (index>0 && index<=entries.size()) return entries.get(index-1).id();
        }
        Long id=articleId(ref);
        var found=entries.stream().filter(e -> id==null?ref.equals(e.title()):id==e.id()).toList();
        if (found.size()!=1) throw SiteException.invalid("未在该专栏唯一找到这篇文章，请核对文章 #编号");
        return found.get(0).id();
    }

    private static int index(String token) {
        if (token.matches("[1-9][0-9]{0,8}")) return Integer.parseInt(token);
        String chars="零一二三四五六七八九";
        token=token.replace('两','二');
        if (token.length()==1 && chars.contains(token)) return chars.indexOf(token);
        if (!token.matches("[一二三四五六七八九]?十[一二三四五六七八九]?")) return -1;
        return 10*(token.startsWith("十")?1:chars.indexOf(token.charAt(0)))+
                (token.endsWith("十")?0:chars.indexOf(token.charAt(token.length()-1)));
    }

    int destination(Object value, int from, int size) {
        String position=value instanceof Integer ? value.toString() : token(value);
        String text=QUOTED.matcher(source).replaceAll(" ");
        if ("UP".equals(position) && text.matches("(?s).*(?:上移|往上|向上|前移|提前一).*")) return from-1;
        if ("DOWN".equals(position) && text.matches("(?s).*(?:下移|往下|向下|后移|往后一).*")) return from+1;
        if (text.matches("(?s).*(?:最后|末尾|最末|尾部|最底|置底).*") && ("END".equals(position) || Integer.toString(size).equals(position))) return size-1;
        int to=index(position);
        if (to==1 && text.matches("(?s).*(?:置顶|开头|最前|首位|第一|排首).*")) return 0;
        if (to>0 && INDEX.matcher(text).results().anyMatch(m -> index(m.group(1))==to)) return to-1;
        throw SiteException.invalid("请明确移动方向或目标位置，例如移到第 2 位");
    }
}
