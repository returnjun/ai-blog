package daoha.top.test.dao;

import daoha.top.infrastructure.dao.IArticleDao;
import daoha.top.infrastructure.dao.IArticleDao.OwnedFilter;
import daoha.top.infrastructure.dao.IArticleDao.PublicFilter;
import daoha.top.infrastructure.dao.po.ArticlePO;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class ArticleMapperIT extends MapperIntegrationSupport {
    private ArticlePO newDraft(IArticleDao articles, String type, String visibility) {
        ArticlePO draft = new ArticlePO();
        draft.setOwnerId(ownerId());
        draft.setSlug("it-" + UUID.randomUUID());
        draft.setArticleType(type);
        draft.setVisibility(visibility);
        assertEquals(1, articles.insertDraft(draft));
        assertNotNull(draft.getId());
        return articles.findOwnedById(ownerId(), draft.getId());
    }

    @Test
    void draftEditingPublicationAndRestorationRespectOwnerStateAndVersion() {
        IArticleDao articles = mapper(IArticleDao.class);
        ArticlePO draft = newDraft(articles, "DIARY", null);
        long owner = ownerId();
        long other = otherOwnerId();
        long id = draft.getId();
        assertEquals(owner, draft.getOwnerId());
        assertEquals("PRIVATE", draft.getVisibility());
        assertEquals("DRAFT", draft.getStatus());
        assertEquals("", draft.getBodyMarkdown());
        assertEquals("[]", draft.getTags());
        assertNotNull(draft.getCreatedAt());
        assertNotNull(draft.getUpdatedAt());
        assertNull(draft.getPublishedAt());
        assertNull(articles.findOwnedById(other, id));
        assertNull(articles.findPublicById(id));
        assertEquals(0, articles.takeOffline(owner, id, 0));
        assertEquals(0, articles.restore(owner, id, 0));

        draft.setTitle("私密日记");
        draft.setBodyMarkdown("第一稿");
        draft.setOwnerId(other);
        assertEquals(0, articles.autosaveDraft(draft));
        draft.setOwnerId(owner);
        assertEquals(1, articles.autosaveDraft(draft));
        assertEquals(0, articles.autosaveDraft(draft));
        assertEquals(0, articles.publish(other, id, 1));
        assertEquals(1, articles.publish(owner, id, 1));
        assertNull(articles.findPublicBySlug(draft.getSlug()));
        ArticlePO published = articles.findOwnedById(owner, id);
        LocalDateTime firstPublication = published.getPublishedAt();
        assertNotNull(firstPublication);
        assertEquals(2, published.getVersion());
        assertEquals("PUBLISHED", published.getStatus());
        assertEquals(0, articles.autosaveDraft(published));

        published.setBodyMarkdown("明确保存的新正文");
        published.setVisibility("PUBLIC");
        published.setOwnerId(other);
        assertEquals(0, articles.saveEdits(published));
        published.setOwnerId(owner);
        assertEquals(1, articles.saveEdits(published));
        assertEquals(0, articles.saveEdits(published));
        assertEquals("明确保存的新正文", articles.findPublicById(id).getBodyMarkdown());
        assertEquals(1, articles.takeOffline(owner, id, 3));
        assertNull(articles.findPublicById(id));
        assertEquals(1, articles.publish(owner, id, 4));
        assertEquals(firstPublication, articles.findPublicBySlug(draft.getSlug()).getPublishedAt());

        assertEquals(0, articles.moveToTrash(other, id, 5));
        assertEquals(1, articles.moveToTrash(owner, id, 5));
        assertNull(articles.findPublicById(id));
        assertFalse(articles.listOwned(owner, new OwnedFilter(false, List.of(), null, null, null), 0, 10).stream()
                .anyMatch(row -> row.getId() == id));
        var removedDiaries = new OwnedFilter(true, List.of("PUBLISHED"), "DIARY", null, null);
        assertEquals(1, articles.countOwned(owner, removedDiaries));
        assertEquals(id, articles.listOwned(owner, removedDiaries, 0, 10).get(0).getId());
        ArticlePO trashed = articles.findOwnedById(owner, id);
        assertNotNull(trashed.getDeletedAt());
        assertEquals(0, articles.saveEdits(trashed));
        assertEquals(0, articles.restore(other, id, 6));
        assertEquals(1, articles.restore(owner, id, 6));
        assertEquals(7, articles.findPublicById(id).getVersion());
        assertEquals(0, articles.countOwned(owner, new OwnedFilter(true, List.of(), null, null, null)));
    }

    @Test
    void publicSearchArchiveAndFeaturesUseTheSameVisibilityRules() {
        IArticleDao articles = mapper(IArticleDao.class);
        String marker = "it-" + UUID.randomUUID();
        jdbc().update("INSERT INTO category (name, slug) VALUES (?, ?)", marker, marker);
        Long category = jdbc().queryForObject("SELECT id FROM category WHERE slug = ?", Long.class, marker);
        jdbc().update("INSERT INTO media_asset (owner_id, object_key, original_name, mime_type, status, visibility) "
                + "VALUES (?, ?, 'cover.jpg', 'image/jpeg', 'READY', 'PUBLIC')", ownerId(), marker);
        Long cover = jdbc().queryForObject("SELECT id FROM media_asset WHERE owner_id = ? AND object_key = ?",
                Long.class, ownerId(), marker);

        ArticlePO tech = newDraft(articles, "TECH", "PUBLIC");
        tech.setCategoryId(category);
        tech.setCoverMediaId(cover);
        tech.setContentDate(LocalDate.of(2026, 11, 25));
        tech.setTitle("索引");
        tech.setSummary("收录 " + marker + " 以及字面字符 %_");
        tech.setBodyMarkdown("![封面](/media/" + cover + ")");
        tech.setTags("[\"Java\"]");
        tech.setFeaturedRank(0);
        assertEquals(1, articles.saveEdits(tech));
        assertEquals(1, articles.publish(ownerId(), tech.getId(), 1));
        ArticlePO found = articles.findPublicBySlug(tech.getSlug());
        assertEquals(category, found.getCategoryId());
        assertEquals(cover, found.getCoverMediaId());
        assertEquals(tech.getContentDate(), found.getContentDate());
        assertEquals(tech.getBodyMarkdown(), found.getBodyMarkdown());
        assertEquals(tech.getSummary(), found.getSummary());
        assertEquals(tech.getTags(), found.getTags());
        assertEquals(0, found.getFeaturedRank());

        // 使用相同关键词、标签和精选排名验证独立页面、草稿、私密文章的边界。
        for (String type : List.of("PAGE", "LIFE", "DIARY")) {
            ArticlePO related = newDraft(articles, type, type.equals("DIARY") ? "PRIVATE" : "PUBLIC");
            related.setTitle(marker);
            related.setFeaturedRank(0);
            related.setTags("[\"Java\"]");
            assertEquals(1, articles.autosaveDraft(related));
            if (!type.equals("LIFE")) {
                assertEquals(1, articles.publish(ownerId(), related.getId(), 1));
            }
            if (type.equals("PAGE")) {
                assertNotNull(articles.findPublicBySlug(related.getSlug()));
            }
        }

        LocalDateTime first = found.getPublishedAt();
        PublicFilter archive = new PublicFilter("TECH", category, "Java", marker, first, first.plusSeconds(1));
        assertEquals(1, articles.countPublic(archive));
        assertEquals(tech.getId(), articles.listPublic(archive, 0, 1).get(0).getId());
        ArticlePO summaryOnly = articles.listPublicSummaries(archive, 0, 1).get(0);
        assertEquals(tech.getSummary(), summaryOnly.getSummary());
        assertNull(summaryOnly.getBodyMarkdown(), "摘要投影不从数据库取回 LONGTEXT 正文");
        assertTrue(articles.listPublic(archive, 1, 1).isEmpty());
        assertEquals(0, articles.countPublic(new PublicFilter("TECH", category, "Jav", null, null, null)));
        assertEquals(0, articles.countPublic(new PublicFilter(null, category, null, null, null, first)));
        assertEquals(1, articles.countPublic(new PublicFilter(null, category, null, "%_", null, null)));
        assertEquals(1, articles.countPublic(new PublicFilter(null, null, "Java", marker, null, null)));
        assertEquals(1, articles.countPublic(new PublicFilter("PAGE", null, "Java", marker, null, null)));
        List<ArticlePO> featured = articles.listPublicFeatured(100);
        assertTrue(featured.stream().anyMatch(row -> row.getId().equals(tech.getId())));
        assertFalse(featured.stream().anyMatch(row -> marker.equals(row.getTitle())));

        // 显式保存允许清空封面、分类、精选和摘要，避免动态 SQL 忽略 null。
        found.setCoverMediaId(null);
        found.setCategoryId(null);
        found.setFeaturedRank(null);
        found.setSummary(null);
        assertEquals(1, articles.saveEdits(found));
        ArticlePO cleared = articles.findPublicById(tech.getId());
        assertNull(cleared.getCoverMediaId());
        assertNull(cleared.getCategoryId());
        assertNull(cleared.getFeaturedRank());
        assertNull(cleared.getSummary());
    }
}
