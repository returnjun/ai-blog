package daoha.top.domain.showcase.service;

import daoha.top.domain.activity.service.StudioActivityService;
import daoha.top.domain.publication.model.valobj.PublicationAction;
import daoha.top.domain.publication.model.valobj.PublicationTimestamp;
import daoha.top.domain.publication.service.factory.PublicationRuleFactory;
import daoha.top.domain.showcase.adapter.repository.IShowcaseRepository;
import daoha.top.domain.showcase.model.entity.ShowcaseDetails;
import daoha.top.domain.showcase.model.entity.ShowcaseEntry;
import daoha.top.domain.showcase.model.entity.ShowcaseFields;
import daoha.top.types.exception.SiteException;
import daoha.top.types.model.PageResult;
import org.springframework.transaction.annotation.Transactional;
import java.time.Instant;

/** 统一作品和工具目录的归属、回收站、并发控制与媒体行锁协议。 */
public abstract class ShowcaseEditor<T extends ShowcaseDetails<T>> {
    private final IShowcaseRepository<T> repository;
    private final PublicationRuleFactory publication;
    private final StudioActivityService activity;
    private final String activityPrefix;
    private static final String STATE_CONFLICT = "记录的版本或展示状态已变化，请刷新后重试";

    protected ShowcaseEditor(IShowcaseRepository<T> repository, PublicationRuleFactory publication,
                             StudioActivityService activity, String activityPrefix) {
        this.repository = repository;
        this.publication = publication;
        this.activity = activity;
        this.activityPrefix = activityPrefix;
    }

    protected static long offset(int page, int size) {
        if (page < 1 || size < 1 || size > 100) throw SiteException.invalid("页码须为正整数，每页 1 到 100 项");
        return ((long) page - 1) * size;
    }

    public ShowcaseEntry<T> publicBySlug(String slug) {
        return repository.publicBySlug(ShowcaseFields.slug(slug)).orElseThrow(() -> SiteException.notFound("内容不存在"));
    }

    public ShowcaseEntry<T> owned(long ownerId, long id) {
        return repository.owned(ownerId, id).orElseThrow(() -> SiteException.notFound("内容不存在"));
    }

    @Transactional(readOnly = true)
    public PageResult<ShowcaseEntry<T>> listOwned(long ownerId, boolean inTrash, int page, int size) {
        return new PageResult<>(repository.listOwned(ownerId, inTrash, offset(page, size), size),
                repository.countOwned(ownerId, inTrash));
    }

    @Transactional
    public ShowcaseEntry<T> create(long ownerId, T input) {
        return create(ownerId, input, null);
    }

    @Transactional
    public ShowcaseEntry<T> create(long ownerId, T input, String publicationTime) {
        T details = input.normalized();
        Instant preset = publicationTime(publicationTime, null, true);
        publication.forWrite(ownerId, details, false).check();
        long id = repository.create(ownerId, details, preset);
        activity.record(ownerId, activityPrefix + "CREATE", id);
        return owned(ownerId, id);
    }

    @Transactional
    public ShowcaseEntry<T> update(long ownerId, long id, Integer version, T input) {
        return update(ownerId, id, version, input, null);
    }

    @Transactional
    public ShowcaseEntry<T> update(long ownerId, long id, Integer version, T input, String publicationTime) {
        ShowcaseEntry<T> current = versioned(ownerId, id, version);
        if (current.deletedAt() != null) throw SiteException.conflict("请先恢复回收站中的记录");
        T details = input.normalized();
        boolean draft = "DRAFT".equals(current.status());
        Instant selected = publicationTime(publicationTime, draft ? current.draftPublishedAt() : current.publishedAt(), draft);
        publication.forWrite(ownerId, details, "PUBLISHED".equals(current.status())).check();
        if (!repository.update(ownerId, id, version, details, draft ? null : selected, draft ? selected : null)) throw conflict();
        activity.record(ownerId, activityPrefix + "EDIT", id);
        return owned(ownerId, id);
    }

    @Transactional
    public ShowcaseEntry<T> change(long ownerId, long id, Integer version, PublicationAction action) {
        ShowcaseEntry<T> current = versioned(ownerId, id, version);
        publication.forTransition(ownerId, current.details(), current.status(), current.deletedAt() != null,
                action, STATE_CONFLICT).check();
        if (!repository.change(ownerId, id, version, action)) throw conflict();
        activity.record(ownerId, activityPrefix + action.name(), id);
        return owned(ownerId, id);
    }

    private static Instant publicationTime(String text, Instant previous, boolean draft) {
        if (text == null) return previous;
        if (text.isEmpty()) {
            if (!draft) throw SiteException.invalid("已发布过的内容不能清空发布时间");
            return null;
        }
        return PublicationTimestamp.pastOrPresent(PublicationTimestamp.parse(text), "发布时间不能晚于当前时间");
    }

    private ShowcaseEntry<T> versioned(long ownerId, long id, Integer version) {
        if (version == null || version < 0) throw SiteException.invalid("请提供读取时的版本号");
        ShowcaseEntry<T> current = owned(ownerId, id);
        if (current.version() != version) throw conflict();
        return current;
    }

    private static SiteException conflict() {
        return SiteException.conflict(STATE_CONFLICT);
    }
}
