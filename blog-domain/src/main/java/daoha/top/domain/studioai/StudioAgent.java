package daoha.top.domain.studioai;

import com.alibaba.fastjson.JSON;
import java.util.*;

/** 意图判别仅接收站主本人的要求及当前对话上下文。工具结果只能用于回答或填写已授权的操作。 */
public interface StudioAgent {
    enum Action {
        REPLY, ASK, DRAFT("create_draft"), PUBLISH_NEW("publish_article"), PUBLISH_EXISTING("publish_existing"),
        EDIT("update_article","update_article_metadata"), VISIBILITY("change_visibility"),
        INSERT_IMAGE("insert_image"), RESTORE("restore_article"),
        SEO_EDIT("update_article_seo"), SEO_RESET("reset_article_seo");
        private final List<String> ops;
        Action(String... names) { ops=List.of(names); }
        public boolean permits(String name) { return ops.contains(name); }
        public List<String> operations() { return ops; }
        boolean needsTarget() { return this!=DRAFT && this!=PUBLISH_NEW && !ops.isEmpty(); }
        boolean seo() { return this==SEO_EDIT || this==SEO_RESET; }
    }

    record FriendRef(long id, long version) {}
    record State(String pending, Long articleId, Integer version, List<Long> choices, List<Long> images,
                 List<Long> confirmMedia, FriendRef friend, Long seoVersion) {
        public State(String pending, Long articleId, Integer version, List<Long> choices, List<Long> images,
                     List<Long> confirmMedia) {
            this(pending, articleId, version, choices, images, confirmMedia, null, null);
        }
        static State forFriend(FriendRef friend) {
            return new State("", null, null, List.of(), List.of(), List.of(), friend, null);
        }
        static State empty() { return new State("",null,null,List.of(),List.of(),List.of()); }
        /** 仅为识别意图提供上下文，不代表授权。写入时仍须再次核对编号、归属和版本。 */
        public Long referenceHint(String message) {
            if (FriendIntent.relevant(message, this)) return null;
            return StudioArticleReference.resolve("",message,this,!choices.isEmpty()).id();
        }
        static State afterReply(Optional<StudioAiModel.ArticleRead> read) {
            return read.map(r->new State("",r.id(),r.version(),List.of(),List.of(),List.of(),null,r.seoVersion())).orElseGet(State::empty);
        }
        State asking(String request,boolean follow,boolean refersToPrevious,List<Long> photos) {
            boolean retain=follow || refersToPrevious;
            return new State(request,retain?articleId:null,retain?version:null,follow?choices:List.of(),photos,
                    follow?confirmMedia:List.of(),null,retain?seoVersion:null);
        }
        boolean stale(Long id,int currentVersion) {
            return id.equals(articleId) && !Objects.equals(version,currentVersion);
        }
        public String json() {
            var obj = new LinkedHashMap<String,Object>();
            obj.put("pending",pending);
            obj.put("articleId",articleId);
            obj.put("version",version);
            obj.put("choices",choices);
            obj.put("images",images);
            obj.put("confirmMedia",confirmMedia);
            if (friend!=null) obj.put("friend",Map.of("id",friend.id(),"version",friend.version()));
            if (seoVersion!=null) obj.put("seoVersion",seoVersion);
            // List.of() 可能复用同一空列表。MySQL 的 JSON 会重排键，不能存对象图引用。
            return JSON.toJSONString(obj,com.alibaba.fastjson.serializer.SerializerFeature.DisableCircularReferenceDetect);
        }
        public static State read(String json) {
            var obj=JSON.parseObject(json);
            var link=obj.getJSONObject("friend");
            return new State(obj.getString("pending"),obj.getLong("articleId"),obj.getInteger("version"),
                    obj.getJSONArray("choices").toJavaList(Long.class),obj.getJSONArray("images").toJavaList(Long.class),
                    obj.getJSONArray("confirmMedia").toJavaList(Long.class),
                    link==null?null:new FriendRef(link.getLongValue("id"),link.getLongValue("version")),obj.getLong("seoVersion"));
        }
    }

    sealed interface Decision permits FriendIntent, Intent {}
    record FriendIntent(String operation, String target, String evidence, Map<String,Object> fields) implements Decision {
        public static boolean relevant(String text, State state) {
            return state.friend()!=null || mentionsLinks(text) || mentionsLinks(state.pending());
        }
        static boolean mentionsLinks(String text) {
            return text.contains("友链") || text.contains("友情链接") || text.contains("友情連結")
                    || text.toLowerCase(Locale.ROOT).contains("friend link");
        }
    }
    record Intent(Action action, String target, String question, String webQuery, String visibility,
                  boolean continuation, boolean useImages, boolean confirmMedia, String evidence,
                  String literalField, String literalValue) implements Decision {
        // 仅接受完整、肯定的单条发文命令。不能从引文、问句或“先别发布”等片段推导发布授权。
        private static final java.util.regex.Pattern RELEASE = java.util.regex.Pattern.compile(
                "(?:请|帮我|请帮我)?(?:把|将)?(?:刚才|刚刚|上一|这|那)?(?:那篇|这篇|篇)?(?:草稿|文章|稿件)?(?:直接|立即|现在)?公开发布[。！!]?");

        Action forTarget(String request, Long resolved, Long previous) {
            if (action == Action.VISIBILITY && resolved != null && resolved.equals(previous)
                    && !"PRIVATE".equals(visibility) && RELEASE.matcher(request.strip()).matches())
                return Action.PUBLISH_EXISTING;
            return action;
        }

        /** 用户已给出完整参数的单字段操作。只接收原话，不让另一次生成改写用户给定的值。 */
        Optional<Result> literalEdit(String request) {
            if (action!=Action.EDIT || !Set.of("title","summary").contains(literalField)
                    || literalValue.isBlank() || !request.contains(literalValue) || !webQuery.isBlank())
                return Optional.empty();
            return Optional.of(new Result("","update_article_metadata",Map.of(literalField,literalValue)));
        }
    }
    record Result(String text, String operation, Map<String,Object> fields) {
        public static Result reply(String text) { return new Result(text,null,Map.of()); }
    }

    Decision identify(String model, List<StudioAiModel.ChatLine> recent, State state, String request, int images, int files);

    Result respondToIntent(String model, List<StudioAiModel.ChatLine> history, String instruction,
                           List<StudioAiModel.Image> images, StudioAiModel.Tools tools,
                           Action action, String target);
}
