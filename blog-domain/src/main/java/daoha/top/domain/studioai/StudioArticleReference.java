package daoha.top.domain.studioai;

import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/** 把模型对原文的指代解析成会话中可核实的编号。标题检索交给文章领域。 */
record StudioArticleReference(Long id,String title) {
    private static final Pattern NUMBER=Pattern.compile("(?:#|文章编号|文章\\s*ID|编号)\\s*([1-9]\\d{0,17})(?!\\d)",Pattern.CASE_INSENSITIVE);
    private static final Pattern ONLY_NUMBER=Pattern.compile("(?:选|选择|就是)?\\s*([1-9]\\d{0,17})\\s*号?[。！!]?");
    private static final Pattern PREVIOUS=Pattern.compile("刚才|刚刚|刚写|刚发|刚保存|上一[篇条个]|这[篇份条]|那[篇份条]|前面那|刚改|原文|上文");
    private static final Pattern DIRECT=Pattern.compile("^(?:请|你|帮我|麻烦|再|直接|把|将|给|对|改|修改|编辑|发布|公开|查阅|阅读|查看|恢复|一下|\\s)*+(?:"+PREVIOUS.pattern()+")");
    private static final Pattern QUOTED=Pattern.compile("《[^》]*》|“[^”]*”|「[^」]*」|\"[^\"]*\"");
    private static final Pattern CHANGE=Pattern.compile("改成|改为|换成|换为|更名为|命名为|替换为|设置为|设为|更新为|调整为|[\\r\\n]");
    private static final Pattern ORDINAL=Pattern.compile("第\\s*([一二三四五六1-6])\\s*[篇个条项份]");
    private static final Pattern ANSWER=Pattern.compile("^[请我就要选择是用按确认\\s]*+(?:第\\s*[一二三四五六0-9]|#|编号|文章编号|[1-9])");
    private static final StudioArticleReference UNKNOWN=new StudioArticleReference(null,"");
    private static final Pattern LOOKUP=Pattern.compile(
            "^(?:请|帮我|请帮我|麻烦|给我|直接|\\s)*(?:查阅|查看|查询|查找|查|搜索|读取|阅读|看看)(?:一下)?\\s*"+
            "(?:本站|站内|我的)?(?:文章|博客|博文|草稿)\\s*(?:[《「“][^》」”]{1,200}[》」”]|#\\s*[1-9]\\d{0,17})");

    /** 只从操作对象中取编号，不解析引文、示例以及替换后的新内容。 */
    static String subject(String text) {
        var quoted=QUOTED.matcher(text);
        var masked=new StringBuilder(text);
        while (quoted.find()) masked.replace(quoted.start(),quoted.end()," ".repeat(quoted.end()-quoted.start()));
        var change=CHANGE.matcher(masked);
        return change.find()?text.substring(0,change.start()):text;
    }

    static String unquoted(String text) {
        return maskQuotes(subject(text));
    }

    static String maskQuotes(String text) {
        return QUOTED.matcher(text).replaceAll(" ").strip();
    }

    static boolean selection(String message,List<Long> choices) {
        return !choices.isEmpty() && ANSWER.matcher(unquoted(message)).find();
    }

    /** 已指明查询对象时不能根据意图识别阶段的猜测断言资料不存在。 */
    static boolean explicitLookup(String request) {
        return LOOKUP.matcher(request).find();
    }

    /** 只要建议的请求交给只读生成，不能让意图识别器代替助手回答或授权写入。 */
    static boolean adviceOnly(String request) {
        return QUOTED.matcher(request).replaceAll(" ").matches(
                "(?s).*(?:仅|只)(?:需|要|想要|想听)?(?:(?:提供|给出|给我|给|提|说|做)[^，。！？\\n]{0,16})?(?:建议|点评|分析|意见)(?:即可|就好|就行)?[。！!\\s]*$");
    }

    static Long choice(String message,List<Long> choices) {
        if (!selection(message,choices)) return null;
        var answer=unquoted(message);
        var ordinal=ORDINAL.matcher(answer);
        if (ordinal.find()) {
            String token=ordinal.group(1);
            if (ordinal.find() || NUMBER.matcher(answer).find()) return null;
            int pos="一二三四五六".indexOf(token);
            if (pos<0) pos=Integer.parseInt(token)-1;
            return pos<choices.size()?choices.get(pos):null;
        }
        Long id=number(answer,true);
        return id!=null && choices.contains(id)?id:null;
    }
    private static Long number(String text,boolean standalone) {
        var id=NUMBER.matcher(text);
        if (id.find()) {
            Long result=Long.valueOf(id.group(1));
            return id.find()?null:result;
        }
        var only=ONLY_NUMBER.matcher(text);
        return standalone && only.matches()?Long.valueOf(only.group(1)):null;
    }

    /** 相册和媒体与文章的主键空间独立，模型返回的同号文章不能代替站主选择原稿。 */
    static boolean albumSubject(String message,StudioAgent.State state) {
        var text=unquoted(message);
        if (!StudioAgent.AlbumIntent.relevant(text,state)) return false;
        if (text.matches("(?is).*(?:相册|相簿|相冊|影集|album|照片|图片|媒体)\\s*(?:编号|ID)?\\s*#?\\s*[1-9]\\d*.*")) return true;
        if (text.matches("(?is).*(?:文章|草稿|博客|博文|页面|原稿|这篇|那篇|article|post).*")) return false;
        return StudioAgent.AlbumIntent.mentions(text) || state.album()!=null &&
                text.matches("(?is).*(?:照片|图片|封面|图注|第.{1,6}张|这本|该相|改名|重命名|设为公开|设为私密).*");
    }

    static StudioArticleReference resolve(String modelTarget,String message,StudioAgent.State state,boolean follow) {
        if (albumSubject(message,state) || StudioAgent.ShowcaseIntent.subject(message,state)) return UNKNOWN;
        String title=modelTarget.strip().replaceFirst("^《(.+)》$","$1").strip();
        if (follow && !state.choices().isEmpty()) {
            Long id=choice(message,state.choices());
            return id==null?UNKNOWN:new StudioArticleReference(id,"");
        }
        String source=subject(message);
        String plain=unquoted(message);
        Long explicit=number(plain,follow && state.articleId()==null);
        if (explicit!=null) {
            if (title.equals(explicit.toString()) || title.equals("#"+explicit) ||
                    title.isBlank() && !PREVIOUS.matcher(plain).find())
                return new StudioArticleReference(explicit,"");
            return UNKNOWN;
        }
        if (NUMBER.matcher(plain).find()) return UNKNOWN;
        // “把北京的雪这篇文章改为…” 中的“这篇”不能覆盖已点名的原稿。
        boolean named=!title.isBlank() && !title.equalsIgnoreCase("LAST") && !title.matches("#[0-9]+")
                && (!PREVIOUS.matcher(title).lookingAt() || source.contains("《"+title+"》"));
        if (named && source.toLowerCase(Locale.ROOT).contains(title.toLowerCase(Locale.ROOT)))
            return new StudioArticleReference(null,title);
        // “这篇”前有未识别的原题，不能只凭模型的 LAST 覆盖用户点名的文章。
        if (PREVIOUS.matcher(plain).find() && !DIRECT.matcher(plain).find()) return UNKNOWN;
        if (state.articleId()!=null && state.choices().isEmpty() && !source.contains("《") &&
                (DIRECT.matcher(plain).find() || title.equalsIgnoreCase("LAST") || follow && title.isBlank()))
            return new StudioArticleReference(state.articleId(),"");
        if (follow && named && state.pending().lines().map(StudioArticleReference::subject)
                .anyMatch(line->line.toLowerCase(Locale.ROOT).contains(title.toLowerCase(Locale.ROOT))))
            return new StudioArticleReference(null,title);
        return UNKNOWN;
    }
}
