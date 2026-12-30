package daoha.top.domain.showcase.adapter.repository;

import daoha.top.domain.showcase.model.entity.ShowcaseEntry;
import daoha.top.domain.publication.model.valobj.PublicationAction;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/** 目录写入限定管理员、版本与状态，返回实际发生的变更。 */
public interface IShowcaseRepository<T> {
    Optional<ShowcaseEntry<T>> publicBySlug(String slug);
    Optional<ShowcaseEntry<T>> owned(long ownerId, long id);
    List<ShowcaseEntry<T>> listOwned(long ownerId, boolean inTrash, long offset, int size);
    long countOwned(long ownerId, boolean inTrash);
    long create(long ownerId, T details, Instant draftPublishedAt);
    boolean update(long ownerId, long id, int version, T details, Instant publishedAt, Instant draftPublishedAt);
    boolean change(long ownerId, long id, int version, PublicationAction action);
}
