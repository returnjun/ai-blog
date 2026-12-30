package daoha.top.infrastructure.adapter.repository;

import com.alibaba.fastjson.JSON;
import daoha.top.domain.content.adapter.repository.IArticleRepository;
import daoha.top.domain.content.model.entity.PublicArticleEntity;
import daoha.top.domain.content.model.entity.PublicArticleSummary;
import daoha.top.domain.content.model.entity.ManagedArticle;
import daoha.top.domain.publication.model.valobj.PublicationAction;
import daoha.top.domain.content.model.valobj.ArticleContent;
import daoha.top.domain.content.model.valobj.ArticleManagementFilter;
import daoha.top.domain.content.model.valobj.ArticleSearch;
import daoha.top.domain.content.model.valobj.ArticleSeo;
import daoha.top.types.exception.SiteException;
import daoha.top.types.model.PageResult;
import daoha.top.infrastructure.dao.IArticleDao;
import daoha.top.infrastructure.dao.ISiteSettingDao;
import daoha.top.infrastructure.dao.po.ArticlePO;
import org.springframework.stereotype.Repository;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.dao.DataIntegrityViolationException;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Stream;

/** 调用文章 Mapper 的公开详情查询，把数据库表示转换为内容域使用的实体。 */
@Repository
public class ArticleRepository implements IArticleRepository {
    private final IArticleDao articleDao;
    private final ISiteSettingDao settings;

    public ArticleRepository(IArticleDao articleDao, ISiteSettingDao settings) {
        this.articleDao = articleDao;
        this.settings = settings;
    }

    @Override
    public Optional<PublicArticleEntity> findPublicBySlug(String slug) {
        return Optional.ofNullable(articleDao.findPublicBySlug(slug)).map(this::toPublicArticle);
    }

    @Override
    public PageResult<PublicArticleSummary> search(ArticleSearch filter, long offset, int size) {
        LocalDateTime from = null, before = null;
        if (filter.publishedDate() != null) {
            var setting = settings.findByKey("site_timezone");
            var zone = ZoneId.of(setting == null ? "Asia/Shanghai" : JSON.parseObject(setting.getSettingValue(), String.class));
            // 分别换算两个本地零点，兼容夏令时。UTC 列可继续使用索引范围查询。
            var date = filter.publishedDate();
            from = databaseTime(date.atStartOfDay(zone).toInstant());
            before = databaseTime(date.plusDays(1).atStartOfDay(zone).toInstant());
            // 站点日期位于 MySQL DATETIME 的首尾两天时，越界的一侧无需限制。
            if (from.getYear() < 1000) from = null;
            if (before.getYear() > 9999) before = null;
        }
        var criteria = new IArticleDao.PublicFilter(filter.type(), filter.tag(), filter.keyword(), from, before, filter.seriesId());
        var items = articleDao.listPublicSummaries(criteria, offset, size).stream().map(this::toSummary).toList();
        return new PageResult<>(items, articleDao.countPublic(criteria));
    }

    private PublicArticleSummary toSummary(ArticlePO row) {
        return new PublicArticleSummary(row.getId(), row.getSlug(), row.getArticleType(), row.getTitle(), row.getSummary(),
                row.getCoverMediaId(), JSON.parseArray(row.getTags(), String.class),
                row.getContentDate(), utc(row.getPublishedAt()), publicUpdatedAt(row), seo(row),
                row.getSeriesId(), row.getSeriesName());
    }

    private Instant publicUpdatedAt(ArticlePO row) {
        var seoTime = row.getSeoUpdatedAt();
        return utc(seoTime != null && seoTime.isAfter(row.getUpdatedAt()) ? seoTime : row.getUpdatedAt());
    }

    private ArticleSeo seo(ArticlePO row) {
        return row.getSeoVersion() == null ? null : new ArticleSeo(row.getSeoTitle(), row.getSeoDescription(),
                row.getCoverAlt(), row.isNoIndex(), row.getSeoVersion());
    }

    @Override
    public Optional<ManagedArticle> findOwned(long owner, long id) {
        return Optional.ofNullable(articleDao.findOwnedById(owner, id)).map(this::toManaged);
    }

    @Override
    public Optional<ManagedArticle> findOwnedBySlug(long owner, String slug) {
        return Optional.ofNullable(articleDao.findOwnedBySlug(owner, slug)).map(this::toManaged);
    }

    @Override
    public PageResult<ManagedArticle> listOwned(long owner, ArticleManagementFilter filter, long offset, int size) {
        List<String> statuses = switch (filter.shelf()) {
            case DRAFTS -> List.of("DRAFT");
            case FINISHED -> List.of("PUBLISHED", "OFFLINE");
            case ACTIVE, TRASH -> List.of();
        };
        var criteria = new IArticleDao.OwnedFilter(filter.shelf() == ArticleManagementFilter.Shelf.TRASH,
                statuses, filter.type(), filter.visibility(), filter.title());
        var items = articleDao.listOwned(owner, criteria, offset, size).stream().map(this::toManaged).toList();
        return new PageResult<>(items, articleDao.countOwned(owner, criteria));
    }

    @Override
    public long createDraft(long owner, ArticleContent content, Instant draftPublishedAt) {
        ArticlePO row = writable(owner, null, content, draftPublishedAt);
        row.setInitialCommentsOpen(ArticleContent.supportsComments(content.slug()));
        try {
            articleDao.insertDraft(row);
            return row.getId();
        } catch (DataIntegrityViolationException e) {
            throw writeConflict(e);
        }
    }

    @Override
    public boolean save(long owner, long id, int version, Long previousSeriesId, ArticleContent content, boolean autosave,
                        Instant publishedAt, Instant draftPublishedAt) {
        ArticlePO row = writable(owner, previousSeriesId, content, draftPublishedAt);
        row.setPublishedAt(databaseTime(publishedAt));
        row.setId(id);
        row.setVersion(version);
        try {
            return (autosave ? articleDao.autosaveDraft(row) : articleDao.saveEdits(row)) == 1;
        } catch (DataIntegrityViolationException e) {
            throw writeConflict(e);
        }
    }

    private RuntimeException writeConflict(DataIntegrityViolationException error) {
        if (error instanceof DuplicateKeyException) return SiteException.conflict("该文章地址已被使用");
        if (error.getMostSpecificCause() instanceof java.sql.SQLException sql && sql.getErrorCode() == 1452)
            return SiteException.conflict("引用的媒体或专栏已经变化，请刷新后重试");
        return error;
    }

    @Override
    public boolean transition(long owner, long id, int version, PublicationAction action) {
        return switch (action) {
            case PUBLISH -> articleDao.publish(owner, id, version) == 1;
            case OFFLINE -> articleDao.takeOffline(owner, id, version) == 1;
            case TRASH -> articleDao.moveToTrash(owner, id, version) == 1;
            case RESTORE -> articleDao.restore(owner, id, version) == 1;
        };
    }

    @Override
    public boolean publishPublic(long owner, long id, int version, Instant publishedAt) {
        return articleDao.publishPublic(owner, id, version, databaseTime(publishedAt)) == 1;
    }

    @Override
    public boolean schedule(long owner, long id, int version, Long previousSeriesId, ArticleContent content, Instant at, List<Long> publicMedia) {
        ArticlePO row = writable(owner, previousSeriesId, content, null);
        row.setId(id);
        row.setVersion(version);
        row.setScheduledAt(databaseTime(at));
        row.setScheduledMedia(JSON.toJSONString(publicMedia == null ? List.of() : publicMedia));
        try {
            return articleDao.schedule(row) == 1;
        } catch (DataIntegrityViolationException e) {
            throw writeConflict(e);
        }
    }

    @Override
    public boolean cancelSchedule(long owner, long id, int version) {
        return articleDao.cancelSchedule(owner, id, version) == 1;
    }

    @Override
    public List<DueArticle> due(int limit) {
        return articleDao.due(limit).stream()
                .map(row -> new DueArticle(row.getOwnerId(), row.getId(), row.getVersion()))
                .toList();
    }

    @Override
    public boolean publishDue(long owner, long id, int version) {
        return articleDao.publishDue(owner, id, version) == 1;
    }

    @Override
    public boolean failSchedule(long owner, long id, int version) {
        return articleDao.failSchedule(owner, id, version) == 1;
    }

    private ArticlePO writable(long owner, Long previousSeriesId, ArticleContent content, Instant draftPublishedAt) {
        // 变更归属与专栏管理统一先锁专栏、后写文章。双向转移按相同的编号顺序加锁。
        if (!Objects.equals(previousSeriesId, content.seriesId())) {
            var ids = Stream.of(previousSeriesId, content.seriesId()).filter(Objects::nonNull).sorted().toList();
            for (long id : ids) {
                if (articleDao.findSeries(owner, id, true) != null) continue;
                if (Objects.equals(previousSeriesId, id)) throw SiteException.conflict("原专栏已删除，请重新加载文章");
                throw SiteException.notFound("专栏不存在");
            }
        }
        ArticlePO row = new ArticlePO();
        row.setSeriesId(content.seriesId());
        row.setOwnerId(owner);
        row.setSlug(content.slug());
        row.setArticleType(content.articleType());
        row.setTitle(content.title());
        row.setSummary(content.summary());
        row.setBodyMarkdown(content.bodyMarkdown());
        row.setCoverMediaId(content.coverMediaId());
        row.setTags(JSON.toJSONString(content.tags()));
        row.setVisibility(content.visibility());
        row.setContentDate(content.contentDate());
        row.setDraftPublishedAt(databaseTime(draftPublishedAt));
        row.setFeaturedRank(content.featuredRank());
        return row;
    }

    private ManagedArticle toManaged(ArticlePO row) {
        var content = new ArticleContent(row.getSlug(), row.getArticleType(), row.getTitle(), row.getSummary(),
                row.getBodyMarkdown(), row.getCoverMediaId(),
                JSON.parseArray(row.getTags(), String.class), row.getVisibility(), row.getContentDate(),
                row.getFeaturedRank(), row.getSeriesId());
        List<Long> approvals = row.getScheduledMedia() == null ? List.of()
                : List.copyOf(JSON.parseArray(row.getScheduledMedia(), Long.class));
        return new ManagedArticle(row.getId(), content, row.getStatus(), row.getVersion(), utc(row.getCreatedAt()),
                utc(row.getUpdatedAt()), utc(row.getPublishedAt()), utc(row.getDeletedAt()), utc(row.getDraftPublishedAt()),
                utc(row.getScheduledAt()), approvals, row.isScheduleFailed(), row.getSeriesName());
    }

    private LocalDateTime databaseTime(Instant time) {
        return time == null ? null : LocalDateTime.ofInstant(time, ZoneOffset.UTC);
    }

    private Instant utc(LocalDateTime time) {
        return time == null ? null : time.toInstant(ZoneOffset.UTC);
    }

    /** 标签存为 JSON 文字数组，DATETIME(6) 按建表约定保存 UTC。 */
    private PublicArticleEntity toPublicArticle(ArticlePO article) {
        return new PublicArticleEntity(
                article.getId(), article.getSlug(), article.getArticleType(), article.getTitle(),
                article.getSummary(), article.getBodyMarkdown(),
                article.getCoverMediaId(), JSON.parseArray(article.getTags(), String.class),
                article.getContentDate(), utc(article.getPublishedAt()), publicUpdatedAt(article), seo(article),
                article.getSeriesId(), article.getSeriesName());
    }
}
