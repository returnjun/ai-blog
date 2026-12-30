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
    record SeriesRef(long id, long version, boolean deletePending) {
        SeriesRef current() { return deletePending ? new SeriesRef(id, version, false) : this; }
    }
    /** 公开确认只记录本轮新增的媒体编号。已有成员与顺序通过相册版本锁定。 */
    record AlbumPublication(String title, String description, List<Long> additions) {
        public AlbumPublication { additions=List.copyOf(additions); }
    }
    record AlbumRef(long id, long version, boolean deletePending, AlbumPublication publication) {
        AlbumRef current() { return id==0 ? null : new AlbumRef(id,version,false,null); }
    }
    /** 编号仅在同一种目录内有效。待确认变更只在服务端保存，不作为下一次模型调用的参数。 */
    record ShowcaseRef(boolean project, long id, int version, String operation, Map<String,Object> fields) {
        public ShowcaseRef { fields=Map.copyOf(fields); }
        ShowcaseRef current() { return id==0 ? null : new ShowcaseRef(project,id,version,"",Map.of()); }
    }
    record State(String pending, Long articleId, Integer version, List<Long> choices, List<Long> images,
                 List<Long> confirmMedia, FriendRef friend, Long seoVersion, SeriesRef series, AlbumRef album, ShowcaseRef showcase) {
        public State(String pending, Long articleId, Integer version, List<Long> choices, List<Long> images,
                     List<Long> confirmMedia, FriendRef friend, Long seoVersion, SeriesRef series, AlbumRef album) {
            this(pending,articleId,version,choices,images,confirmMedia,friend,seoVersion,series,album,null);
        }
        static State forShowcase(ShowcaseRef ref) {
            return new State("",null,null,List.of(),List.of(),List.of(),null,null,null,null,ref);
        }
        public State(String pending, Long articleId, Integer version, List<Long> choices, List<Long> images,
                     List<Long> confirmMedia, FriendRef friend, Long seoVersion, SeriesRef series) {
            this(pending,articleId,version,choices,images,confirmMedia,friend,seoVersion,series,null);
        }
        static State forAlbum(AlbumRef ref) {
            return new State("",null,null,List.of(),List.of(),List.of(),null,null,null,ref);
        }
        public State(String pending, Long articleId, Integer version, List<Long> choices, List<Long> images,
                     List<Long> confirmMedia, FriendRef friend, Long seoVersion) {
            this(pending, articleId, version, choices, images, confirmMedia, friend, seoVersion, null);
        }
        State withSeries(SeriesRef ref) {
            return new State(pending,articleId,version,choices,images,confirmMedia,friend,seoVersion,ref);
        }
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
            if (FriendIntent.relevant(message, this) || SeriesIntent.mentions(message)
                    || ShowcaseIntent.subject(message,this)) return null;
            return StudioArticleReference.resolve("",message,this,!choices.isEmpty()).id();
        }
        static State afterReply(Optional<StudioAiModel.ArticleRead> read) {
            return read.map(r->new State("",r.id(),r.version(),List.of(),List.of(),List.of(),null,r.seoVersion())).orElseGet(State::empty);
        }
        State asking(String request,boolean follow,boolean refersToPrevious,List<Long> photos) {
            boolean retain=follow || refersToPrevious;
            return new State(request,retain?articleId:null,retain?version:null,follow?choices:List.of(),photos,
                    follow?confirmMedia:List.of(),null,retain?seoVersion:null,series==null?null:series.current(),
                    album==null?null:album.current(),showcase==null?null:showcase.current());
        }
        boolean stale(Long id,int currentVersion) {
            return id.equals(articleId) && !Objects.equals(version,currentVersion);
        }
        public String json() { return json(true); }
        public String modelJson() { return json(false); }
        private String json(boolean stored) {
            var obj = new LinkedHashMap<String,Object>();
            obj.put("pending",pending);
            obj.put("articleId",articleId);
            obj.put("version",version);
            obj.put("choices",choices);
            obj.put("images",images);
            obj.put("confirmMedia",confirmMedia);
            if (friend!=null) obj.put("friend",Map.of("id",friend.id(),"version",friend.version()));
            if (showcase!=null && (stored || showcase.id()>0)) {
                var ref=new LinkedHashMap<String,Object>();
                ref.put("project",showcase.project());
                ref.put("id",showcase.id());
                ref.put("version",showcase.version());
                if (stored) {
                    ref.put("operation",showcase.operation());
                    ref.put("fields",showcase.fields());
                }
                obj.put("showcase",ref);
            }
            if (series!=null) obj.put("series", Map.of("id",series.id(),"version",series.version(),
                    "deletePending",series.deletePending()));
            if (album!=null && (stored || album.id()>0)) {
                var ref=new LinkedHashMap<String,Object>();
                ref.put("id",album.id());
                ref.put("version",album.version());
                if (stored) {
                    ref.put("deletePending",album.deletePending());
                    var publish=album.publication();
                    if (publish!=null) ref.put("publication",Map.of("title",publish.title(),
                            "description",publish.description(),"additions",publish.additions()));
                }
                obj.put("album",ref);
            }
            if (seoVersion!=null) obj.put("seoVersion",seoVersion);
            // List.of() 可能复用同一空列表。MySQL 的 JSON 会重排键，不能存对象图引用。
            return JSON.toJSONString(obj,com.alibaba.fastjson.serializer.SerializerFeature.DisableCircularReferenceDetect);
        }
        public static State read(String json) {
            var obj=JSON.parseObject(json);
            var link=obj.getJSONObject("friend");
            var series=obj.getJSONObject("series");
            var album=obj.getJSONObject("album");
            var entry=obj.getJSONObject("showcase");
            var publish=album==null?null:album.getJSONObject("publication");
            return new State(obj.getString("pending"),obj.getLong("articleId"),obj.getInteger("version"),
                    obj.getJSONArray("choices").toJavaList(Long.class),obj.getJSONArray("images").toJavaList(Long.class),
                    obj.getJSONArray("confirmMedia").toJavaList(Long.class),
                    link==null?null:new FriendRef(link.getLongValue("id"),link.getLongValue("version")),obj.getLong("seoVersion"),
                    series==null?null:new SeriesRef(series.getLongValue("id"),series.getLongValue("version"),
                            series.getBooleanValue("deletePending")),
                    album==null?null:new AlbumRef(album.getLongValue("id"),album.getLongValue("version"),
                            album.getBooleanValue("deletePending"),publish==null?null:new AlbumPublication(
                            publish.getString("title"),publish.getString("description"),
                            publish.getJSONArray("additions").toJavaList(Long.class))),
                    entry==null?null:new ShowcaseRef(entry.getBooleanValue("project"),entry.getLongValue("id"),
                            entry.getIntValue("version"),entry.getString("operation"),entry.getJSONObject("fields")));
        }
    }

    sealed interface Decision permits FriendIntent, SeriesIntent, AlbumIntent, ShowcaseIntent, Intent {}
    record ShowcaseIntent(String operation, String target, String evidence, Map<String,Object> fields) implements Decision {
        public static boolean relevant(boolean project,String text,State state) {
            return ShowcaseReferences.relevant(project,text,state);
        }
        public static boolean subject(String text,State state) {
            return relevant(true,text,state) || relevant(false,text,state);
        }
    }
    record AlbumIntent(String operation, String target, String evidence, Map<String,Object> fields) implements Decision {
        public static boolean relevant(String text, State state) {
            return (state.album()!=null || mentions(text) || mentions(state.pending())) && !ShowcaseIntent.subject(text,state);
        }
        public static boolean mentions(String text) {
            return text.contains("相册") || text.contains("相簿") || text.contains("相冊") ||
                    text.contains("影集") || text.toLowerCase(Locale.ROOT).contains("album");
        }
    }
    record SeriesIntent(String operation, String target, String evidence, Map<String,Object> fields) implements Decision {
        public static boolean relevant(String text, State state) {
            return (state.series()!=null || mentions(text) || mentions(state.pending())) && !ShowcaseIntent.subject(text,state);
        }
        /** 目录请求可直接展示查询结果。分析和建议还需要只读生成阶段。 */
        boolean needsAnalysis(String text) {
            return ("read_series".equals(operation) || "list_series".equals(operation)) &&
                    text.matches("(?is).*(?:分析|建议|评价|点评|总结|推荐|比较|对比|合理|规划|如何|怎么|为什么|合适|好不好|是否|哪些.*适合|advice|suggest|analy[sz]e).*");
        }
        public static boolean mentions(String text) {
            return text.contains("专栏") || text.contains("专辑") || text.contains("系列")
                    || text.contains("專欄") || text.toLowerCase(Locale.ROOT).contains("series");
        }
    }
    record FriendIntent(String operation, String target, String evidence, Map<String,Object> fields) implements Decision {
        public static boolean relevant(String text, State state) {
            return (state.friend()!=null || mentionsLinks(text) || mentionsLinks(state.pending())) && !ShowcaseIntent.subject(text,state);
        }
        static boolean mentionsLinks(String text) {
            return text.contains("友链") || text.contains("友情链接") || text.contains("友情連結")
                    || text.toLowerCase(Locale.ROOT).contains("friend link");
        }
    }
    record Intent(Action action, String target, String question, String webQuery, String visibility,
                  boolean continuation, boolean useImages, boolean confirmMedia, String evidence,
                  String literalField, String literalValue, String seriesTarget, boolean createSeries,
                  List<String> resources) implements Decision {
        public Intent { resources=List.copyOf(resources); }
        public Intent(Action action, String target, String question, String webQuery, String visibility,
                      boolean continuation, boolean useImages, boolean confirmMedia, String evidence,
                      String literalField, String literalValue, String seriesTarget, boolean createSeries) {
            this(action,target,question,webQuery,visibility,continuation,useImages,confirmMedia,evidence,
                    literalField,literalValue,seriesTarget,createSeries,List.of());
        }
        public Intent(Action action, String target, String question, String webQuery, String visibility,
                      boolean continuation, boolean useImages, boolean confirmMedia, String evidence,
                      String literalField, String literalValue) {
            this(action,target,question,webQuery,visibility,continuation,useImages,confirmMedia,evidence,
                    literalField,literalValue,"",false);
        }
        // 仅接受完整、肯定的单条发文命令。不能从引文、问句或“先别发布”等片段推导发布授权。
        private static final java.util.regex.Pattern RELEASE = java.util.regex.Pattern.compile(
                "(?:请|帮我|请帮我)?(?:把|将)?(?:刚才|刚刚|上一|这|那)?(?:那篇|这篇|篇)?(?:草稿|文章|稿件)?(?:直接|立即|现在)?公开发布[。！!]?");

        Action forTarget(String request, Long resolved, Long previous) {
            if (action == Action.VISIBILITY && resolved != null && resolved.equals(previous)
                    && !"PRIVATE".equals(visibility) && RELEASE.matcher(request.strip()).matches())
                return Action.PUBLISH_EXISTING;
            return action;
        }

        /** 只有整句明确指向本会话唯一、有版本的原稿时，才已具备完整的发布参数。 */
        static Optional<Intent> explicitRelease(String text,State state) {
            if (state.articleId()==null || state.version()==null || !state.pending().isEmpty()
                    || !state.choices().isEmpty() || !state.confirmMedia().isEmpty()
                    || !RELEASE.matcher(text.strip()).matches()
                    || !state.articleId().equals(StudioArticleReference.resolve("",text,state,false).id()))
                return Optional.empty();
            return Optional.of(new Intent(Action.PUBLISH_EXISTING,"LAST","","","PUBLIC",
                    false,false,false,text,"",""));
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
                           Action action, String target, List<String> resources);
}
