package daoha.top.domain.showcase.service;

import daoha.top.domain.media.service.MediaReferenceService;
import daoha.top.domain.showcase.adapter.repository.IShowcaseRepository;
import daoha.top.domain.showcase.model.entity.ShowcaseDetails;
import daoha.top.domain.showcase.model.entity.ShowcaseEntry;
import daoha.top.domain.showcase.model.entity.ShowcaseFields;
import daoha.top.domain.showcase.model.valobj.ShowcaseAction;
import daoha.top.types.exception.SiteException;
import daoha.top.types.model.PageResult;
import org.springframework.transaction.annotation.Transactional;

/** 统一作品和工具目录的归属、回收站、并发控制与媒体行锁协议。 */
public abstract class ShowcaseEditor<T extends ShowcaseDetails<T>> {
    private final IShowcaseRepository<T> repository;
    private final MediaReferenceService media;

    protected ShowcaseEditor(IShowcaseRepository<T> repository, MediaReferenceService media) {
        this.repository = repository;
        this.media = media;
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
        T details = input.normalized();
        media.check(ownerId, details.mediaId(), details.markdown(), false);
        return owned(ownerId, repository.create(ownerId, details));
    }

    @Transactional
    public ShowcaseEntry<T> update(long ownerId, long id, Integer version, T input) {
        ShowcaseEntry<T> current = versioned(ownerId, id, version);
        if (current.deletedAt() != null) throw SiteException.conflict("请先恢复回收站中的记录");
        T details = input.normalized();
        boolean published = "PUBLISHED".equals(current.status());
        if (published) details.requirePublishable();
        media.check(ownerId, details.mediaId(), details.markdown(), published && details.publicWhenPublished());
        if (!repository.update(ownerId, id, version, details)) throw conflict();
        return owned(ownerId, id);
    }

    @Transactional
    public ShowcaseEntry<T> change(long ownerId, long id, Integer version, ShowcaseAction action) {
        ShowcaseEntry<T> current = versioned(ownerId, id, version);
        if (!current.allows(action)) throw conflict();
        if (action == ShowcaseAction.PUBLISH || action == ShowcaseAction.RESTORE) {
            T details = current.details();
            boolean published = action == ShowcaseAction.PUBLISH || "PUBLISHED".equals(current.status());
            if (published) details.requirePublishable();
            media.check(ownerId, details.mediaId(), details.markdown(), published && details.publicWhenPublished());
        }
        if (!repository.change(ownerId, id, version, action)) throw conflict();
        return owned(ownerId, id);
    }

    private ShowcaseEntry<T> versioned(long ownerId, long id, Integer version) {
        if (version == null || version < 0) throw SiteException.invalid("请提供读取时的版本号");
        ShowcaseEntry<T> current = owned(ownerId, id);
        if (current.version() != version) throw conflict();
        return current;
    }

    private static SiteException conflict() {
        return SiteException.conflict("记录的版本或展示状态已变化，请刷新后重试");
    }
}
