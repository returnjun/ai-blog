package daoha.top.domain.studioai;

import daoha.top.domain.content.adapter.repository.IArticleHistory.Snapshot;
import daoha.top.domain.content.model.entity.ManagedArticle;
import daoha.top.domain.content.model.valobj.ArticleContent;
import daoha.top.domain.content.service.ArticleManagementService;
import daoha.top.domain.media.service.MediaReferenceService;
import daoha.top.types.exception.SiteException;
import java.time.Instant;
import java.util.*;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 每轮最多执行一次授权写入，与任务完成、助手回复共用事务。媒体授权来自会话，模型参数无权增加授权。 */
@Service
public class StudioAgentWriter {
    public static final class MediaQuestion extends RuntimeException {
        private final List<Long> ids;
        MediaQuestion(List<Long> ids,boolean visible) {
            super("是否同意将私密文件 " + ids.stream().map(id -> "#" + id).collect(Collectors.joining("、"))
                    + (visible ? " 随文章一起公开？" : " 用于这篇文章？"));
            this.ids=List.copyOf(ids);
        }
        public List<Long> ids() { return ids; }
    }
    private static final Pattern IMAGE = Pattern.compile("!\\[([^\\]\\r\\n]*)\\]\\(attachment:(\\d{1,3})\\)");
    private static final Set<String> PUBLISH_KEYS = Set.of("articleId", "version", "publishedDate");
    private final ArticleManagementService articles;
    private final StudioEditService edits;

    public StudioAgentWriter(ArticleManagementService articles, StudioEditService edits) {
        this.articles = articles;
        this.edits = edits;
    }

    @Transactional
    public ManagedArticle apply(long owner, String operation, Map<String,Object> fields, List<Long> images,
                                Set<Long> allowedPublicMedia) {
        return apply(owner,operation,fields,images,allowedPublicMedia,null);
    }

    @Transactional
    public ManagedArticle apply(long owner, String operation, Map<String,Object> fields, List<Long> images,
                                Set<Long> allowedPublicMedia, Long seriesId) {
        if (operation == null || fields == null) throw SiteException.invalid("请说明要对文章做什么修改");
        var selected = images == null ? List.<Long>of() : List.copyOf(images);
        var approved = allowedPublicMedia == null ? Set.<Long>of() : Set.copyOf(allowedPublicMedia);
        return switch (operation) {
            case "create_draft", "publish_article" ->
                    create(owner, fields, selected, approved, "publish_article".equals(operation), seriesId);
            case "publish_existing" -> publish(owner, fields, approved, seriesId);
            default -> {
                var plan = edits.plan(owner, new ArticleEdit(operation, fields), true);
                var old = plan.original();
                var proposal = plan.proposed();
                var next = proposal.content();
                if (seriesId != null) {
                    next=next.withSeries(seriesId);
                    proposal=new Snapshot(next,proposal.publishedAt());
                }
                var expose = approvals(owner, old.content(), next, old.published() && next.publicWhenPublished(),
                        selected, approved);
                yield articles.applyReview(owner, old.id(), old.version(), proposal, expose);
            }
        };
    }

    private ManagedArticle create(long owner, Map<String,Object> fields, List<Long> selected,
                                  Set<Long> approved, boolean publish, Long seriesId) {
        var draftFields = new LinkedHashMap<>(fields);
        Instant stamp = null;
        if (publish && draftFields.containsKey("publishedDate")) {
            stamp = ArticleEdit.publicationDay(draftFields.remove("publishedDate"), null);
        }
        var content = edits.plan(owner, new ArticleEdit("create_draft", draftFields), true).proposed().content();
        for (long id : selected) edits.requireImage(owner, id);
        var illustrated = illustrate(content.withSeries(seriesId), selected);
        var expose = approvals(owner, null, illustrated, publish, selected, approved);
        var draft = articles.create(owner, illustrated);
        return publish ? articles.publishPublic(owner, draft.id(), draft.version(), stamp, expose) : draft;
    }

    private ManagedArticle publish(long owner, Map<String,Object> fields, Set<Long> approved, Long seriesId) {
        if (!PUBLISH_KEYS.containsAll(fields.keySet())) throw SiteException.invalid("发布已有文章时请勿同时改写原稿");
        var current = articles.detail(owner, ArticleEdit.articleId(fields));
        current.requireVersion(ArticleEdit.version(fields));
        current.requireEditable(false);
        if (current.published()) throw SiteException.conflict("这篇文章已发布，请勿重复发布");
        if (current.content().bodyMarkdown().isBlank()) throw SiteException.invalid("请先补充这篇文章的正文");
        var stamp = fields.containsKey("publishedDate")
                ? ArticleEdit.publicationDay(fields.get("publishedDate"), current.publishedAt()) : null;
        var expose = approvals(owner, current.content(), current.content(), true, List.of(), approved);
        if (seriesId!=null && !seriesId.equals(current.content().seriesId()))
            current=articles.save(owner,current.id(),current.version(),current.content().withSeries(seriesId),false);
        return articles.publishPublic(owner, current.id(), current.version(), stamp, expose);
    }

    /** 只提交锁定后确实需要转公开的文件。原稿本来就有的私密引用可以随私密文章保留。 */
    private List<Long> approvals(long owner, ArticleContent original, ArticleContent next, boolean visible,
                                 List<Long> selected, Set<Long> approved) {
        var files = edits.privateMedia(owner, next, true);
        var prior = original == null ? Set.<Long>of() :
                MediaReferenceService.references(original.coverMediaId(), original.bodyMarkdown());
        var missing = files.stream().map(StudioEditStore.Picture::id)
                .filter(id -> !approved.contains(id))
                .filter(id -> visible || !prior.contains(id) && !selected.contains(id))
                .toList();
        if (!missing.isEmpty()) throw new MediaQuestion(missing,visible);
        return visible ? files.stream().map(StudioEditStore.Picture::id).toList() : List.of();
    }

    private ArticleContent illustrate(ArticleContent content, List<Long> selected) {
        String source = content.bodyMarkdown();
        String body = IMAGE.matcher(source).replaceAll(match -> {
            int index = Integer.parseInt(match.group(2));
            if (index < 1 || index > selected.size()) throw SiteException.invalid("请核对本次提供的配图编号");
            return java.util.regex.Matcher.quoteReplacement("![" + match.group(1) + "](/media/" + selected.get(index - 1) + "#image)");
        });
        if (body.contains("](attachment:")) throw SiteException.invalid("请使用有效的配图编号");
        var included = MediaReferenceService.references(null, body);
        if (!selected.containsAll(included)) throw SiteException.invalid("新文章只能引用本次选择的配图");
        var result = new StringBuilder(body);
        for (int index = 0; index < selected.size(); index++) {
            long id = selected.get(index);
            if (!included.contains(id)) {
                result.append("\n\n![配图 ").append(index + 1).append("](/media/").append(id).append("#image)");
            }
        }
        if (result.length() > 500_000) throw SiteException.invalid("插图后的稿件超过长度上限");
        return new ArticleContent(content.slug(), content.articleType(), content.title(), content.summary(), result.toString(),
                selected.isEmpty() ? null : selected.get(0), content.tags(), "PRIVATE",
                content.contentDate(), content.featuredRank(), content.seriesId());
    }
}
