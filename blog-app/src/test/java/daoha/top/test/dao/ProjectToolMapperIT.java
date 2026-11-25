package daoha.top.test.dao;

import daoha.top.infrastructure.dao.IProjectDao;
import daoha.top.infrastructure.dao.IToolCatalogDao;
import daoha.top.infrastructure.dao.po.ProjectPO;
import daoha.top.infrastructure.dao.po.ToolCatalogPO;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 验证作品与工具目录在真实 MySQL 中的归属、状态、乐观锁及访客查询。 */
class ProjectToolMapperIT extends MapperIntegrationSupport {

    @Test
    void projectDraftUsesDatabaseDefaultsAndRejectsInvalidChanges() {
        IProjectDao projects = mapper(IProjectDao.class);
        ProjectPO draft = new ProjectPO();
        draft.setOwnerId(ownerId());
        draft.setSlug("draft-" + UUID.randomUUID());
        assertThat(projects.insertDraft(draft)).isEqualTo(1);
        assertThat(draft.getId()).isNotNull();
        long id = draft.getId();
        ProjectPO saved = projects.findByIdForOwner(ownerId(), id);
        assertThat(saved.getName()).isEmpty();
        assertThat(saved.getBodyMarkdown()).isEmpty();
        assertThat(saved.getTechStack()).isEqualTo("[]");
        assertThat(saved.getDevelopmentStage()).isEqualTo("DEVELOPING");
        assertThat(saved.getStatus()).isEqualTo("DRAFT");
        assertThat(saved.getVersion()).isZero();
        assertThat(saved.getCreatedAt()).isNotNull();
        assertThat(saved.getUpdatedAt()).isNotNull();
        assertThat(projects.findByIdForOwner(otherOwnerId(), id)).isNull();
        assertThat(projects.findPublicBySlug(saved.getSlug())).isNull();
        assertThat(projects.takeOffline(ownerId(), id, 0)).isZero();
        assertThatThrownBy(() -> projects.publish(ownerId(), id, 0))
                .hasStackTraceContaining("a published project requires name");

        saved.setTechStack("[17]");
        assertThatThrownBy(() -> projects.updateContent(saved))
                .hasStackTraceContaining("only string elements");
        assertThat(projects.findByIdForOwner(ownerId(), id).getVersion()).isZero();
    }

    @Test
    void projectPublicationFilteringAndRecoveryRespectVersionAndOwner() {
        IProjectDao projects = mapper(IProjectDao.class);
        long existingPublic = projects.countPublic(null, null);
        String tech = "Java-" + UUID.randomUUID();
        String stack = "[\"" + tech + "\"]";
        ProjectPO input = new ProjectPO();
        input.setOwnerId(ownerId());
        input.setSlug("portfolio-" + UUID.randomUUID());
        input.setName("第一个作品");
        input.setSummary("临时简介");
        input.setFeaturedRank(0);
        assertThat(projects.insertDraft(input)).isEqualTo(1);
        long id = input.getId();
        ProjectPO edit = projects.findByIdForOwner(ownerId(), id);
        edit.setName("索引_100% 演示");
        edit.setBodyMarkdown("项目详情");
        edit.setSummary(null);
        edit.setTechStack(stack);
        edit.setRepositoryUrl("https://example.com/source");
        edit.setDemoUrl("/demo");
        edit.setDevelopmentStage("MAINTAINING");
        edit.setOwnerId(otherOwnerId());
        assertThat(projects.updateContent(edit)).isZero();
        edit.setOwnerId(ownerId());
        assertThat(projects.updateContent(edit)).isEqualTo(1);
        assertThat(projects.updateContent(edit)).isZero();
        assertThat(projects.countPublic("MAINTAINING", tech)).isZero();
        assertThat(projects.publish(otherOwnerId(), id, 1)).isZero();
        assertThat(projects.publish(ownerId(), id, 1)).isEqualTo(1);
        assertThat(projects.publish(ownerId(), id, 2)).isZero();

        ProjectPO page = projects.findPublicBySlug(input.getSlug());
        assertThat(page.getSummary()).isNull();
        assertThat(page.getBodyMarkdown()).isEqualTo("项目详情");
        assertThat(page.getTechStack()).isEqualTo(stack);
        assertThat(page.getRepositoryUrl()).isEqualTo("https://example.com/source");
        assertThat(page.getDemoUrl()).isEqualTo("/demo");
        assertThat(projects.countPublic(null, null)).isEqualTo(existingPublic + 1);
        assertThat(projects.listPublic(null, null, 0, 1)).extracting(ProjectPO::getId).containsExactly(id);
        assertThat(projects.listPublic("MAINTAINING", null, 0, 1)).extracting(ProjectPO::getId).containsExactly(id);
        assertThat(projects.countPublic(null, tech)).isEqualTo(1);
        assertThat(projects.countPublic("MAINTAINING", tech)).isEqualTo(1);
        assertThat(projects.listPublic("MAINTAINING", tech, 0, 1)).extracting(ProjectPO::getId).containsExactly(id);
        assertThat(projects.listPublic("COMPLETED", tech, 0, 1)).isEmpty();
        assertThat(projects.countPublic("MAINTAINING", tech.substring(1))).isZero();
        assertThat(projects.listFeatured(1)).extracting(ProjectPO::getId).containsExactly(id);
        assertThat(projects.countByOwner(ownerId(), "PUBLISHED", "MAINTAINING", "_100%", false)).isEqualTo(1);
        assertThat(projects.listByOwner(ownerId(), "PUBLISHED", "MAINTAINING", "_100%", false, 0, 1))
                .extracting(ProjectPO::getId).containsExactly(id);
        assertThat(projects.listByOwner(ownerId(), null, null, null, false, 1, 1)).isEmpty();
        assertThat(projects.countByOwner(otherOwnerId(), null, null, null, false)).isZero();
        assertThat(projects.countByOwner(ownerId(), null, "COMPLETED", null, false)).isZero();

        assertThat(projects.restore(ownerId(), id, 2)).isZero();
        assertThat(projects.moveToTrash(ownerId(), id, 2)).isEqualTo(1);
        assertThat(projects.findPublicBySlug(input.getSlug())).isNull();
        assertThat(projects.countPublic(null, null)).isEqualTo(existingPublic);
        assertThat(projects.listPublic("MAINTAINING", tech, 0, 1)).isEmpty();
        assertThat(projects.countByOwner(ownerId(), "PUBLISHED", null, null, true)).isEqualTo(1);
        assertThat(projects.findByIdForOwner(ownerId(), id).getDeletedAt()).isNotNull();
        assertThat(projects.takeOffline(ownerId(), id, 3)).isZero();
        assertThat(projects.restore(ownerId(), id, 2)).isZero();
        assertThat(projects.restore(ownerId(), id, 3)).isEqualTo(1);
        assertThat(projects.findPublicBySlug(input.getSlug()).getVersion()).isEqualTo(4);
        assertThat(projects.takeOffline(ownerId(), id, 4)).isEqualTo(1);
        assertThat(projects.countPublic(null, null)).isEqualTo(existingPublic);
        assertThat(projects.countPublic(null, tech)).isZero();
        assertThat(projects.publish(ownerId(), id, 5)).isEqualTo(1);
    }

    @Test
    void toolRequiresAnEntryToPublishAndOnlyPublicLiveToolsAreVisible() {
        IToolCatalogDao tools = mapper(IToolCatalogDao.class);
        long existingPublic = tools.countPublic();
        ToolCatalogPO seed = new ToolCatalogPO();
        seed.setOwnerId(ownerId());
        seed.setSlug("formatter-" + UUID.randomUUID());
        seed.setName("格式化_100%");
        assertThat(tools.insertDraft(seed)).isEqualTo(1);
        long id = seed.getId();
        ToolCatalogPO details = tools.findByIdForOwner(ownerId(), id);
        assertThat(details.getStatus()).isEqualTo("DRAFT");
        assertThat(details.getVisibility()).isEqualTo("PRIVATE");
        assertThat(details.getDescription()).isEmpty();
        assertThat(details.getEntryUrl()).isNull();
        assertThat(details.getCreatedAt()).isNotNull();
        assertThat(details.getUpdatedAt()).isNotNull();
        assertThat(tools.findByIdForOwner(otherOwnerId(), id)).isNull();
        assertThatThrownBy(() -> tools.publish(ownerId(), id, 0))
                .hasStackTraceContaining("a published tool requires name and entry_url");
        details.setEntryUrl("/tools/formatter");
        details.setDescription("使用说明");
        assertThat(tools.updateContent(details)).isEqualTo(1);
        assertThat(tools.updateContent(details)).isZero();
        assertThat(tools.publish(ownerId(), id, 1)).isEqualTo(1);
        assertThat(tools.findPublicBySlug(seed.getSlug())).isNull();
        assertThat(tools.countPublic()).isEqualTo(existingPublic);

        ToolCatalogPO makePublic = tools.findByIdForOwner(ownerId(), id);
        makePublic.setVisibility("PUBLIC");
        assertThat(tools.updateContent(makePublic)).isEqualTo(1);
        ToolCatalogPO visible = tools.findPublicBySlug(seed.getSlug());
        assertThat(visible.getDescription()).isEqualTo("使用说明");
        assertThat(visible.getEntryUrl()).isEqualTo("/tools/formatter");
        assertThat(tools.countPublic()).isEqualTo(existingPublic + 1);
        assertThat(tools.listPublic(0, 1)).extracting(ToolCatalogPO::getId).containsExactly(id);
        assertThat(tools.countByOwner(ownerId(), "PUBLISHED", "PUBLIC", "_100%", false)).isEqualTo(1);
        assertThat(tools.listByOwner(ownerId(), "PUBLISHED", "PUBLIC", "_100%", false, 0, 1))
                .extracting(ToolCatalogPO::getId).containsExactly(id);
        assertThat(tools.countByOwner(ownerId(), "PUBLISHED", "PRIVATE", null, false)).isZero();
        assertThat(tools.listByOwner(otherOwnerId(), null, null, null, false, 0, 1)).isEmpty();
        assertThat(tools.takeOffline(otherOwnerId(), id, 3)).isZero();
        assertThat(tools.moveToTrash(ownerId(), id, 3)).isEqualTo(1);
        assertThat(tools.countPublic()).isEqualTo(existingPublic);
        assertThat(tools.findPublicBySlug(seed.getSlug())).isNull();
        assertThat(tools.countByOwner(ownerId(), null, null, null, true)).isEqualTo(1);
        assertThat(tools.restore(ownerId(), id, 3)).isZero();
        assertThat(tools.restore(ownerId(), id, 4)).isEqualTo(1);
        assertThat(tools.findPublicBySlug(seed.getSlug()).getVersion()).isEqualTo(5);
        assertThat(tools.takeOffline(ownerId(), id, 5)).isEqualTo(1);
        assertThat(tools.findPublicBySlug(seed.getSlug())).isNull();
        assertThat(tools.publish(ownerId(), id, 6)).isEqualTo(1);
    }
}
