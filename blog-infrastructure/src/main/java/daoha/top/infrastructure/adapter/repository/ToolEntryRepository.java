package daoha.top.infrastructure.adapter.repository;

import daoha.top.domain.showcase.adapter.repository.IToolEntryRepository;
import daoha.top.domain.showcase.model.entity.ToolEntry;
import daoha.top.domain.showcase.model.entity.ShowcaseEntry;
import daoha.top.domain.publication.model.valobj.PublicationAction;
import daoha.top.infrastructure.dao.IToolCatalogDao;
import daoha.top.infrastructure.dao.po.ToolCatalogPO;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

/** 工具仓储，负责 DAO、持久化对象与领域模型之间的转换。 */
@Repository
public class ToolEntryRepository implements IToolEntryRepository {
    private final IToolCatalogDao dao;

    public ToolEntryRepository(IToolCatalogDao dao) { this.dao = dao; }

    @Override
    public Optional<ShowcaseEntry<ToolEntry>> publicBySlug(String slug) {
        return Optional.ofNullable(dao.findPublicBySlug(slug)).map(this::entry);
    }

    @Override
    public List<ShowcaseEntry<ToolEntry>> listPublic(long offset, int size) {
        return dao.listPublic(offset, size).stream().map(this::entry).toList();
    }

    @Override
    public long countPublic() {
        return dao.countPublic();
    }

    @Override
    public Optional<ShowcaseEntry<ToolEntry>> owned(long ownerId, long id) {
        return Optional.ofNullable(dao.findByIdForOwner(ownerId, id)).map(this::entry);
    }

    @Override
    public List<ShowcaseEntry<ToolEntry>> listOwned(long ownerId, boolean inTrash, long offset, int size) {
        return dao.listByOwner(ownerId, null, null, null, inTrash, offset, size).stream().map(this::entry).toList();
    }

    @Override
    public long countOwned(long ownerId, boolean inTrash) {
        return dao.countByOwner(ownerId, null, null, null, inTrash);
    }

    @Override
    public long create(long ownerId, ToolEntry details, Instant draftPublishedAt) {
        ToolCatalogPO row = toRow(ownerId, details);
        row.setDraftPublishedAt(databaseTime(draftPublishedAt));
        dao.insertDraft(row);
        return row.getId();
    }

    @Override
    public boolean update(long ownerId, long id, int version, ToolEntry details,
                          Instant publishedAt, Instant draftPublishedAt) {
        ToolCatalogPO row = toRow(ownerId, details);
        row.setId(id);
        row.setVersion(version);
        row.setPublishedAt(databaseTime(publishedAt));
        row.setDraftPublishedAt(databaseTime(draftPublishedAt));
        return dao.updateContent(row) == 1;
    }

    @Override
    public boolean change(long ownerId, long id, int version, PublicationAction action) {
        return switch (action) {
            case PUBLISH -> dao.publish(ownerId, id, version);
            case OFFLINE -> dao.takeOffline(ownerId, id, version);
            case TRASH -> dao.moveToTrash(ownerId, id, version);
            case RESTORE -> dao.restore(ownerId, id, version);
        } == 1;
    }

    private ToolCatalogPO toRow(long ownerId, ToolEntry details) {
        ToolCatalogPO row = new ToolCatalogPO();
        row.setOwnerId(ownerId);
        row.setName(details.name());
        row.setSlug(details.slug());
        row.setDescription(details.description());
        row.setIconMediaId(details.iconMediaId());
        row.setEntryUrl(details.entryUrl());
        row.setVisibility(details.visibility());
        row.setSortOrder(details.sortOrder());
        return row;
    }

    private ShowcaseEntry<ToolEntry> entry(ToolCatalogPO row) {
        ToolEntry details = new ToolEntry(row.getName(), row.getSlug(), row.getDescription(), row.getIconMediaId(),
                row.getEntryUrl(), row.getVisibility(), row.getSortOrder());
        return new ShowcaseEntry<>(row.getId(), details, row.getStatus(), row.getVersion(),
                utc(row.getDeletedAt()), utc(row.getCreatedAt()), utc(row.getUpdatedAt()),
                utc(row.getPublishedAt()), utc(row.getDraftPublishedAt()));
    }

    private static LocalDateTime databaseTime(Instant value) {
        return value == null ? null : LocalDateTime.ofInstant(value, ZoneOffset.UTC);
    }

    private static Instant utc(LocalDateTime value) {
        return value == null ? null : value.toInstant(ZoneOffset.UTC);
    }
}
