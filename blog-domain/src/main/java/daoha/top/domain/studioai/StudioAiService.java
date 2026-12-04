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
    private static final int MAX_IMAGE_BYTES = 12 * 1024 * 1024;
    private static final Set<String> IMAGE_TYPES = Set.of("image/jpeg","image/png","image/webp","image/gif");
    private static final Set<String> ARTICLE_TYPES = Set.of("TECH","LIFE","DIARY");
    private static final Pattern ATTACHMENT = Pattern.compile("!\\[([^\\]\\r\\n]*)\\]\\(attachment:(\\d{1,3})\\)");
    private static final Pattern LOCAL_MEDIA = Pattern.compile("/media/\\d+");

    public record Detail(StudioAiStore.Conversation conversation, List<StudioAiStore.Message> messages) {}
    private final StudioAiStore store;
    private final StudioAiModel model;
    private final ArticleManagementService articles;
    private final MediaLibraryService library;
    private final IMediaAssetRepository assets;
    private final TransactionTemplate transactions;

    public StudioAiService(StudioAiStore store, StudioAiModel model, ArticleManagementService articles,
                           MediaLibraryService library, IMediaAssetRepository assets, TransactionTemplate transactions) {
        this.store = store;
        this.model = model;
        this.articles = articles;
        this.library = library;
        this.assets = assets;
        this.transactions = transactions;
    }

    public StudioAiStore.Conversation create(long owner) { return store.create(owner); }
    public List<StudioAiStore.Conversation> list(long owner) { return store.list(owner); }
    public Detail detail(long owner, long id) { return new Detail(store.get(owner, id), store.history(owner, id)); }

    public Detail send(long owner, long id, String key, String text, List<Long> images, String action, String type) {
        if (key == null || !key.matches("[0-9a-fA-F]{8}(?:-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}"))
            throw SiteException.invalid("请求编号无效，请重新发送");
        if (!"CHAT".equals(action) && !"PUBLISH".equals(action)) throw SiteException.invalid("请选择对话或发布");
        if (type == null || !ARTICLE_TYPES.contains(type)) throw SiteException.invalid("请选择有效的文章类型");
        String instruction = text == null ? "" : text.strip();
        if (images == null) images = List.of();
        if (images.size() > 4 || images.stream().anyMatch(i -> i == null || i < 1) || new HashSet<>(images).size() != images.size())
            throw SiteException.invalid("每次最多选择四张不同的图片");
        var selected = List.copyOf(images);
        if (instruction.length() > 12000 || instruction.isBlank() && selected.isEmpty())
            throw SiteException.invalid("请填写不超过 12000 字的说明，或附上图片");
        boolean publish = action.equals("PUBLISH");
        var turn = transactions.execute(status -> {
            var started = store.begin(owner, id, key, instruction, selected, action, type);
            if (!started.state().equals("DONE")) validateImages(owner, selected);
            return started;
        });
        if (turn.state().equals("DONE")) return detail(owner, id);
        try {
            var history = store.recentCompleted(owner, id, 24);
            var answer = model.respond(context(history), instruction, readImages(owner, selected), publish, type, tools(owner, id));
            transactions.executeWithoutResult(status -> {
                if (publish) {
                    var article = publication(answer, selected, type);
                    String message = "已发布《" + article.title() + "》。";
                    store.finish(owner, id, key, turn.lease(), message, article.slug());
                    selected.stream().sorted().forEach(mediaId -> library.visibility(owner, mediaId, "PUBLIC"));
                    var draft = articles.create(owner, article);
                    articles.transition(owner, draft.id(), draft.version(), PublicationAction.PUBLISH);
                } else {
                    if (answer.text() == null || answer.text().isBlank()) throw new StudioAiModel.Unavailable("模型未返回回复，可重试本条消息");
                    store.finish(owner, id, key, turn.lease(), answer.text(), null);
                }
            });
        } catch (RuntimeException e) {
            store.fail(owner, id, key, turn.lease());
            throw e;
        }
        return detail(owner, id);
    }

    private void validateImages(long owner, List<Long> selected) {
        long total = 0;
        for (long id : selected.stream().sorted().toList()) {
            var image = assets.lock(owner, id);
            if (image == null || !image.ready() || !IMAGE_TYPES.contains(image.mime()) || image.size() < 1)
                throw SiteException.invalid("请选择自己媒体库中已就绪的图片");
            total += image.size();
            if (total > MAX_IMAGE_BYTES) throw SiteException.invalid("图片合计大小不能超过 12 MiB");
        }
    }

    private List<StudioAiModel.Image> readImages(long owner, List<Long> selected) {
        var result = new ArrayList<StudioAiModel.Image>();
        int remaining = MAX_IMAGE_BYTES;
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

    private List<StudioAiModel.ChatLine> context(List<StudioAiStore.Message> rows) {
        var recent = new ArrayDeque<StudioAiModel.ChatLine>();
        int remaining = 24000;
        for (int i = rows.size() - 1; i >= 0 && remaining > 0; i--) {
            var row = rows.get(i);
            String content = row.content();
            if (!row.mediaIds().isEmpty()) content += "\n（该轮附有 " + row.mediaIds().size() + " 张图片）";
            if (row.articleSlug() != null) content += "\n文章地址 /articles/" + row.articleSlug();
            if (content.length() > remaining) content = content.substring(0, remaining);
            remaining -= content.length();
            recent.addFirst(new StudioAiModel.ChatLine(row.role(), content));
        }
        return List.copyOf(recent);
    }

    private StudioAiModel.Tools tools(long owner, long id) {
        return new StudioAiModel.Tools() {
            public String searchArticles(String query, int page) { return store.searchArticles(owner, query, page); }
            public String readArticle(long articleId, int offset) { return store.readArticle(owner, articleId, offset); }
            public String searchProjects(String query, int page) { return store.searchProjects(owner, query, page); }
            public String readProject(long projectId, int offset) { return store.readProject(owner, projectId, offset); }
            public String searchMemory(String query, int page) { return store.searchMemory(owner, id, query, page); }
            public String readMemory(int offset) {
                var rows = store.history(owner, id, offset, 2);
                var entries = rows.stream().limit(1).map(m -> Map.of("id", m.id(), "role", m.role(), "content", m.content(),
                        "articleSlug", Objects.toString(m.articleSlug(), ""))).toList();
                return JSON.toJSONString(Map.of("messages", entries, "nextAfter", rows.size() == 2 ? rows.get(0).id() : 0));
            }
        };
    }

    private ArticleContent publication(StudioAiModel.Answer answer, List<Long> mediaIds, String type) {
        if (answer.title() == null || answer.title().isBlank() || answer.bodyMarkdown() == null || answer.bodyMarkdown().isBlank())
            throw new StudioAiModel.Unavailable("模型没有生成完整文章，可重试发布");
        String body = answer.bodyMarkdown();
        if (LOCAL_MEDIA.matcher(body).find()) throw new StudioAiModel.Unavailable("生成的稿件包含未绑定的媒体地址，请重试");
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

