package daoha.top.infrastructure.adapter.repository;

import com.alibaba.fastjson.JSON;
import daoha.top.domain.showcase.adapter.repository.IProjectRepository;
import daoha.top.domain.showcase.model.entity.Project;
import daoha.top.domain.showcase.model.entity.ShowcaseEntry;
import daoha.top.domain.publication.model.valobj.PublicationAction;
import daoha.top.infrastructure.dao.IProjectDao;
import daoha.top.infrastructure.dao.po.ProjectPO;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

/** 作品仓储，负责 DAO、持久化对象与领域模型之间的转换。 */
@Repository
public class ProjectRepository implements IProjectRepository {
    private final IProjectDao dao;

    public ProjectRepository(IProjectDao dao) { this.dao = dao; }

    @Override
    public Optional<ShowcaseEntry<Project>> publicBySlug(String slug) {
        return Optional.ofNullable(dao.findPublicBySlug(slug)).map(this::entry);
    }

    @Override
    public List<ShowcaseEntry<Project>> listPublic(String stage, String tech, long offset, int size) {
        return dao.listPublic(stage, tech, offset, size).stream().map(this::entry).toList();
    }

    @Override
    public long countPublic(String stage, String tech) {
        return dao.countPublic(stage, tech);
    }

    @Override
    public Optional<ShowcaseEntry<Project>> owned(long ownerId, long id) {
        return Optional.ofNullable(dao.findByIdForOwner(ownerId, id)).map(this::entry);
    }

    @Override
    public List<ShowcaseEntry<Project>> listOwned(long ownerId, boolean inTrash, long offset, int size) {
        return dao.listByOwner(ownerId, null, null, null, inTrash, offset, size).stream().map(this::entry).toList();
    }

    @Override
    public long countOwned(long ownerId, boolean inTrash) {
        return dao.countByOwner(ownerId, null, null, null, inTrash);
    }

    @Override
    public long create(long ownerId, Project details, Instant draftPublishedAt) {
        ProjectPO row = toRow(ownerId, details);
        row.setDraftPublishedAt(databaseTime(draftPublishedAt));
        dao.insertDraft(row);
        return row.getId();
    }

    @Override
    public boolean update(long ownerId, long id, int version, Project details,
                          Instant publishedAt, Instant draftPublishedAt) {
        ProjectPO row = toRow(ownerId, details);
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

    private ProjectPO toRow(long ownerId, Project details) {
        ProjectPO row = new ProjectPO();
        row.setOwnerId(ownerId);
        row.setName(details.name());
        row.setSlug(details.slug());
        row.setSummary(details.summary());
        row.setBodyMarkdown(details.bodyMarkdown());
        row.setCoverMediaId(details.coverMediaId());
        row.setTechStack(JSON.toJSONString(details.techStack()));
        row.setRepositoryUrl(details.repositoryUrl());
        row.setDemoUrl(details.demoUrl());
        row.setDevelopmentStage(details.developmentStage());
        row.setFeaturedRank(details.featuredRank());
        row.setSortOrder(details.sortOrder());
        return row;
    }

    private ShowcaseEntry<Project> entry(ProjectPO row) {
        Project details = new Project(row.getName(), row.getSlug(), row.getSummary(), row.getBodyMarkdown(),
                row.getCoverMediaId(), JSON.parseArray(row.getTechStack(), String.class), row.getRepositoryUrl(), row.getDemoUrl(),
                row.getDevelopmentStage(), row.getFeaturedRank(), row.getSortOrder());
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
