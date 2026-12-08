package daoha.top.domain.studioai;

import com.alibaba.fastjson.JSON;
import daoha.top.domain.content.model.valobj.ArticleContent;
import daoha.top.domain.content.service.ArticleManagementService;
import daoha.top.domain.media.adapter.repository.IMediaAssetRepository;
import daoha.top.domain.media.service.MediaLibraryService;
import daoha.top.domain.publication.model.valobj.PublicationAction;
import daoha.top.types.exception.SiteException;
import java.io.IOException;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class StudioAiService {
    private static final int MAX_TURN_BYTES = 12 * 1024 * 1024;
    private static final Set<String> IMAGE_TYPES = Set.of("image/jpeg","image/png","image/webp","image/gif");
    private static final Set<String> ARTICLE_TYPES = Set.of("TECH","LIFE","DIARY");
    private static final Pattern ATTACHMENT = Pattern.compile("!\\[([^\\]\\r\\n]*)\\]\\(attachment:(\\d{1,3})\\)");
    private static final Pattern LOCAL_MEDIA = Pattern.compile("/media/\\d+");
    private static final Pattern PRIVATE_FILES = Pattern.compile("/(?:api/v1/)?admin/ai/attachments(?:/|\\b)", Pattern.CASE_INSENSITIVE);

    public record Detail(StudioAiStore.Conversation conversation, List<StudioAiStore.Message> messages,
                         Map<Long,StudioAiAttachments.Info> files, StudioAiStore.Task latestTask,List<StudioAiStore.Task> failedTasks) {}
    public record Models(String defaultModel, List<String> models, String lastUsedModel, String effectiveModel) {}
    private final StudioAiStore store;
    private final StudioAiModel model;
    private final ArticleManagementService articles;
    private final MediaLibraryService library;
    private final IMediaAssetRepository assets;
    private final StudioAiAttachments attachments;
    private final TransactionTemplate transactions;

    public StudioAiService(StudioAiStore store, StudioAiModel model, ArticleManagementService articles,
                           MediaLibraryService library, IMediaAssetRepository assets, StudioAiAttachments attachments, TransactionTemplate transactions) {
        this.store = store;
        this.model = model;
        this.articles = articles;
        this.library = library;
        this.assets = assets;
        this.attachments = attachments;
        this.transactions = transactions;
    }

    public StudioAiStore.Conversation create(long owner) { return store.create(owner); }
    public List<StudioAiStore.Conversation> list(long owner) { return store.list(owner); }
    @org.springframework.transaction.annotation.Transactional(readOnly=true,isolation=org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
    public Detail detail(long owner, long id) {
        var c=store.get(owner,id);
        var tasks=store.tasks(owner,id);
        return new Detail(c,store.history(owner,id),files(owner,id),tasks.isEmpty()?null:tasks.get(0),
                tasks.stream().filter(t -> "FAILED".equals(t.state())).toList());
    }
    public Models models(long owner) {
        var catalog = model.catalog();
        String last = store.lastUsedModel(owner);
        return new Models(catalog.defaultModel(), catalog.models(), last, effective(catalog, last));
    }

    private record Command(String key,String instruction,List<Long> images,List<Long> files,String action,String type,String requestedModel) {}

    private void validKey(String key) {
        if (key == null || !key.matches("[0-9a-fA-F]{8}(?:-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}"))
            throw SiteException.invalid("请求编号无效，请重新发送");
    }
    private Command command(String key,String text,List<Long> images,List<Long> attachmentIds,String action,String type,String requestedModel) {
        validKey(key);
        if (!"CHAT".equals(action) && !"PUBLISH".equals(action)) throw SiteException.invalid("请选择对话或发布");
        if (type == null || !ARTICLE_TYPES.contains(type)) throw SiteException.invalid("请选择有效的文章类型");
        String instruction = text == null ? "" : text.strip();
        var selected = ids(images);
        var fileIds = ids(attachmentIds);
        if (selected.size() + fileIds.size() > 4) throw SiteException.invalid("每次最多选择四个附件（含图片）");
        if (instruction.length() > 12000 || instruction.isBlank() && selected.isEmpty() && fileIds.isEmpty())
            throw SiteException.invalid("请填写不超过 12000 字的说明，或选择图片、文件");
        if (requestedModel != null && !StudioAiModel.validId(requestedModel))
            throw SiteException.invalid("模型名称无效，请从模型列表中选择");
        return new Command(key,instruction,selected,fileIds,action,type,requestedModel);
    }

    private void bind(long owner,long id,Command c) {
        long total=validateImages(owner,c.images());
        for(long fileId:c.files().stream().sorted().toList()) {
            total+=attachments.bind(owner,id,fileId).size();
            if(total>MAX_TURN_BYTES) throw SiteException.invalid("图片和文件合计不能超过 12 MiB");
        }
    }

    public StudioAiStore.Task submit(long owner,Long id,String key,String text,List<Long> images,List<Long> fileIds,
                                     String action,String type,String requestedModel) {
        var c=command(key,text,images,fileIds,action,type,requestedModel);
        Long known=id==null?store.initialId(owner,key):id;
        String resolved=resolveModel(owner,known,key,requestedModel);
        return transactions.execute(status -> {
            long conversation=id==null?store.initialConversation(owner,key):id;
            var result=store.enqueue(owner,conversation,key,c.instruction(),c.images(),c.files(),action,type,requestedModel,resolved);
            if("NEW".equals(result.state())) bind(owner,conversation,c);
            return store.task(owner,conversation,key);
        });
    }

    public StudioAiStore.Task task(long owner,Long id,String key) {
        validKey(key);
        Long conversation=id==null?store.initialId(owner,key):id;
        if(conversation==null) throw SiteException.notFound("未找到这次提交");
        return store.task(owner,conversation,key);
    }

    public StudioAiStore.Task retry(long owner,long id,String key,Integer attempt) {
        validKey(key);
        if(attempt==null || attempt<1) throw SiteException.invalid("需携带要重试的失败次数");
        var original=store.task(owner,id,key);
        String fallback=original.model()==null && attempt==original.attempt() && "FAILED".equals(original.state())
                ?resolveModel(owner,id,key,null):null;
        return store.retry(owner,id,key,attempt,fallback);
    }

    public Detail send(long owner, long id, String key, String text, List<Long> images, List<Long> attachmentIds,
                       String action, String type,String requestedModel) {
        var c=command(key,text,images,attachmentIds,action,type,requestedModel);
        String resolved=resolveModel(owner,id,key,requestedModel);
        var turn=transactions.execute(status -> {
            var started=store.begin(owner,id,key,c.instruction(),c.images(),c.files(),action,type,requestedModel,resolved);
            if(!"DONE".equals(started.state())) bind(owner,id,c);
            return started;
        });
        if(!"DONE".equals(turn.state())) execute(new StudioAiStore.Work(owner,id,key,c.instruction(),c.images(),c.files(),
                action,type,turn.model(),turn.lease()));
        return detail(owner,id);
    }

    /** No HTTP session is needed; the accepted owner and original model are part of the leased work. */
    public void execute(StudioAiStore.Work work) {
        long owner=work.owner(),id=work.conversationId(); String key=work.requestId();
        var selected=work.images(); var fileIds=work.files(); String type=work.articleType();
        boolean publish="PUBLISH".equals(work.action());
        try {
            var history = store.recentCompleted(owner, id, 24);
            var metadata = files(owner, id);
            var fileContext = new StudioAiFileContext(owner, attachments, metadata);
            var answer = model.respond(work.model(), context(history, metadata), fileContext.instruction(work.text(), fileIds),
                    readImages(owner, selected), publish, type, tools(owner, id, metadata, fileContext));
            transactions.executeWithoutResult(status -> {
                if (publish) {
                    var article = publication(answer, selected, type);
                    String message = "已发布《" + article.title() + "》。";
                    store.finish(owner, id, key, work.lease(), message, article.slug());
                    selected.stream().sorted().forEach(mediaId -> library.visibility(owner, mediaId, "PUBLIC"));
                    var draft = articles.create(owner, article);
                    articles.transition(owner, draft.id(), draft.version(), PublicationAction.PUBLISH);
                } else {
                    if (answer.text() == null || answer.text().isBlank()) throw new StudioAiModel.Unavailable("模型未返回回复，可重试本条消息");
                    store.finish(owner, id, key, work.lease(), answer.text(), null);
                }
            });
        } catch (RuntimeException e) {
            String message=(e instanceof SiteException || e instanceof StudioAiModel.Unavailable) ? e.getMessage() : null;
            if (message==null || message.isBlank()) message="处理未完成，请稍后手动重试。";
            store.fail(owner,id,key,work.lease(),message.substring(0,Math.min(500,message.length())));
            throw e;
        }
    }

    private String resolveModel(long owner, Long id, String key, String requestedModel) {
        String stored = id==null?null:store.storedModel(owner, id, key);
        if (stored != null) return stored;
        String defaultModel = model.defaultModel();
        if (requestedModel == null) {
            String last = store.lastUsedModel(owner);
            if (!StudioAiModel.validId(last) || last.equals(defaultModel)) return defaultModel;
            try {
                return effective(model.catalog(), last);
            } catch (StudioAiModel.Unavailable catalogueUnavailable) {
                // The catalogue cannot currently confirm removal. Keep the known model for this chat attempt.
                return last;
            }
        }
        if (requestedModel.equals(defaultModel)) return defaultModel;
        if (!model.catalog().models().contains(requestedModel))
            throw SiteException.invalid("模型不在当前网关目录中，请重新选择");
        return requestedModel;
    }

    private static String effective(StudioAiModel.Catalog catalog, String last) {
        return last != null && catalog.models().contains(last) ? last : catalog.defaultModel();
    }

    private static List<Long> ids(List<Long> ids) {
        if (ids == null) return List.of();
        if (ids.size() > 4 || ids.stream().anyMatch(i -> i == null || i < 1) || new HashSet<>(ids).size() != ids.size())
            throw SiteException.invalid("请选择不超过四个不同的附件");
        return List.copyOf(ids);
    }

    private Map<Long,StudioAiAttachments.Info> files(long owner, long id) {
        var metadata = new HashMap<Long,StudioAiAttachments.Info>();
        for (var info : attachments.forConversation(owner, id)) metadata.put(info.id(),info);
        return Map.copyOf(metadata);
    }

    private long validateImages(long owner, List<Long> selected) {
        long total = 0;
        for (long id : selected.stream().sorted().toList()) {
            var image = assets.lock(owner, id);
            if (image == null || !image.ready() || !IMAGE_TYPES.contains(image.mime()) || image.size() < 1)
                throw SiteException.invalid("请选择自己媒体库中已就绪的图片");
            total += image.size();
            if (total > MAX_TURN_BYTES) throw SiteException.invalid("图片和文件合计不能超过 12 MiB");
        }
        return total;
    }

    private List<StudioAiModel.Image> readImages(long owner, List<Long> selected) {
        var result = new ArrayList<StudioAiModel.Image>();
        int remaining = MAX_TURN_BYTES;
        for (long id : selected) {
            var download = library.open(owner, id);
            try (var stream = download.stream()) {
                var data = stream.readNBytes(remaining + 1);
                if (download.asset().ownerId() != owner || data.length > remaining || data.length != download.asset().size())
                    throw SiteException.invalid("图片数据已变更，请重新选择");
                result.add(new StudioAiModel.Image(download.asset().mime(), data));
                remaining -= data.length;
            } catch (IOException ex) {
                throw SiteException.conflict("图片暂时无法读取，可重试本条消息");
            }
        }
        return result;
    }

    private List<StudioAiModel.ChatLine> context(List<StudioAiStore.Message> rows, Map<Long,StudioAiAttachments.Info> metadata) {
        var recent = new ArrayDeque<StudioAiModel.ChatLine>();
        int remaining = 24000;
        for (int i = rows.size() - 1; i >= 0 && remaining > 0; i--) {
            var row = rows.get(i);
            String content = row.content();
            if (!row.mediaIds().isEmpty()) content += "\n（该轮附有 " + row.mediaIds().size() + " 张图片）";
            if (!row.attachmentIds().isEmpty()) content += "\n该轮私有文件：" + JSON.toJSONString(fileList(row, metadata));
            if (row.articleSlug() != null) content += "\n文章地址 /articles/" + row.articleSlug();
            if (content.length() > remaining) content = content.substring(0, remaining);
            remaining -= content.length();
            recent.addFirst(new StudioAiModel.ChatLine(row.role(), content));
        }
        return List.copyOf(recent);
    }

    private List<Map<String,Object>> fileList(StudioAiStore.Message message, Map<Long,StudioAiAttachments.Info> files) {
        return message.attachmentIds().stream().map(files::get).filter(Objects::nonNull)
                .map(f -> Map.<String,Object>of("fileId", f.id(), "name", f.name(), "mime", f.mime(), "size", f.size())).toList();
    }

    private StudioAiModel.Tools tools(long owner, long id, Map<Long,StudioAiAttachments.Info> metadata, StudioAiFileContext files) {
        return new StudioAiModel.Tools() {
            public String readAttachment(long fileId, int offset) { return files.read(fileId, offset); }
            public String searchArticles(String query, int page) { return store.searchArticles(owner, query, page); }
            public String readArticle(long articleId, int offset) { return store.readArticle(owner, articleId, offset); }
            public String searchProjects(String query, int page) { return store.searchProjects(owner, query, page); }
            public String readProject(long projectId, int offset) { return store.readProject(owner, projectId, offset); }
            public String searchMemory(String query, int page) { return store.searchMemory(owner, id, query, page); }
            public String readMemory(int offset) {
                var rows = store.history(owner, id, offset, 2);
                var entries = rows.stream().limit(1).map(m -> Map.of("id", m.id(), "role", m.role(), "content", m.content(),
                        "articleSlug", Objects.toString(m.articleSlug(), ""), "attachments", fileList(m, metadata))).toList();
                return JSON.toJSONString(Map.of("messages", entries, "nextAfter", rows.size() == 2 ? rows.get(0).id() : 0));
            }
        };
    }

    private ArticleContent publication(StudioAiModel.Answer answer, List<Long> mediaIds, String type) {
        if (answer.title() == null || answer.title().isBlank() || answer.bodyMarkdown() == null || answer.bodyMarkdown().isBlank())
            throw new StudioAiModel.Unavailable("模型没有生成完整文章，可重试发布");
        String body = answer.bodyMarkdown();
        if (LOCAL_MEDIA.matcher(body).find()) throw new StudioAiModel.Unavailable("生成的稿件包含未绑定的媒体地址，请重试");
        if (PRIVATE_FILES.matcher(body).find()) throw new StudioAiModel.Unavailable("生成的稿件包含私有文件地址，请重试");
        var included = new HashSet<Integer>();
        var matcher = ATTACHMENT.matcher(body);
        var result = new StringBuilder();
        while (matcher.find()) {
            int number = Integer.parseInt(matcher.group(2));
            if (number < 1 || number > mediaIds.size()) throw new StudioAiModel.Unavailable("稿件引用了本次附件以外的图片，请重试");
            included.add(number);
            matcher.appendReplacement(result, Matcher.quoteReplacement("![" + matcher.group(1) + "](/media/" + mediaIds.get(number-1) + "#image)"));
        }
        matcher.appendTail(result);
        for (int n = 1; n <= mediaIds.size(); n++)
            if (!included.contains(n)) result.append("\n\n![配图 ").append(n).append("](/media/").append(mediaIds.get(n-1)).append("#image)");
        return new ArticleContent("ai-" + UUID.randomUUID(),type,answer.title().strip(),answer.summary(),
                result.toString(),null,mediaIds.isEmpty() ? null : mediaIds.get(0),answer.tags(),"PUBLIC",null,null);
    }
}

