package daoha.top.test.dao;

import com.alibaba.fastjson.JSON;
import daoha.top.domain.content.model.valobj.ArticleContent;
import daoha.top.domain.content.service.ArticleManagementService;
import daoha.top.domain.content.service.ArticleSeriesService;
import daoha.top.domain.publication.model.valobj.PublicationAction;
import daoha.top.domain.studioai.StudioAiSeriesReader;
import daoha.top.domain.studioai.StudioAiStore;
import daoha.top.types.exception.SiteException;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class StudioAiSeriesReaderIT extends MapperIntegrationSupport {
    @Autowired ArticleSeriesService series;
    @Autowired ArticleManagementService articles;
    @Autowired StudioAiSeriesReader reader;
    @Autowired StudioAiStore store;

    @Test void listIsOwnerScopedAndIncludesEmptySeriesWithLiteralKeywordAndBoundedPages() {
        long first = series.create(ownerId(), "Java 面试%").id();
        for (int i = 0; i < 12; i++) series.create(ownerId(), "面试 " + i);
        series.create(otherOwnerId(), "面试%");
        var matches = JSON.parseObject(reader.list(ownerId(), " JAVA 面试% ", 1));
        assertEquals(1, matches.getIntValue("total"));
        assertEquals(first, matches.getJSONArray("items").getJSONObject(0).getLongValue("seriesId"));
        var page = JSON.parseObject(reader.list(ownerId(), "面试", 1));
        assertEquals(13, page.getIntValue("total"));
        assertEquals(12, page.getJSONArray("items").size());
        assertEquals(2, page.getIntValue("nextPage"));
        var last = JSON.parseObject(reader.list(ownerId(), "", 2));
        assertFalse(last.getBooleanValue("hasMore"));
        assertEquals("Java 面试%", last.getJSONArray("items").getJSONObject(0).getString("name"));
        assertTrue(JSON.parseObject(reader.read(ownerId(), first, 1)).getJSONArray("items").isEmpty());
        assertThrows(SiteException.class, () -> reader.list(ownerId(), "", 0));
        assertThrows(SiteException.class, () -> reader.list(ownerId(), "a".repeat(201), 1));
        assertEquals(SiteException.Kind.NOT_FOUND, assertThrows(SiteException.class,
                () -> reader.read(otherOwnerId(), first, 1)).kind());
    }

    @Test void directoryPreservesOrderAndVisibilityWithoutDisclosingBodiesOrChangingVersions() {
        long owner = ownerId(), id = series.create(owner, "实习面试").id();
        var ids = new ArrayList<Long>();
        for (int i = 0; i < 13; i++) {
            var article = articles.create(owner, new ArticleContent(null, "TECH", "第 " + i + " 篇", "摘要",
                    "正文", null, List.of(), i == 1 ? "PRIVATE" : "PUBLIC", null, null, id));
            ids.add(article.id());
            if (i == 0) articles.transition(owner, article.id(), article.version(), PublicationAction.PUBLISH);
            if (i == 2) articles.transition(owner, article.id(), article.version(), PublicationAction.TRASH);
        }
        var current = series.detail(owner, id);
        var saved = series.reorder(owner, id, Long.toString(current.version()), ids);
        var page = JSON.parseObject(reader.read(owner, id, 1));
        assertEquals(saved.version(), page.getLongValue("version"));
        assertEquals(13, page.getIntValue("total"));
        var rows = page.getJSONArray("items");
        assertEquals(12, rows.size());
        assertTrue(rows.getJSONObject(0).getBooleanValue("publiclyListed"));
        assertEquals("PRIVATE", rows.getJSONObject(1).getString("visibility"));
        assertTrue(rows.getJSONObject(2).getBooleanValue("inTrash"));
        for (int i = 0; i < rows.size(); i++) {
            var row = rows.getJSONObject(i);
            assertEquals(i + 1, row.getIntValue("position"));
            assertEquals(ids.get(i), row.getLong("articleId"));
            assertEquals(i == 0, row.getBooleanValue("publiclyListed"));
            assertFalse(row.containsKey("bodyMarkdown"));
            assertFalse(row.containsKey("summary"));
        }
        var last = JSON.parseObject(reader.read(owner, id, page.getIntValue("nextPage")));
        assertEquals(13, last.getJSONArray("items").getJSONObject(0).getIntValue("position"));
        assertTrue(JSON.parseObject(reader.read(owner, id, Integer.MAX_VALUE)).getJSONArray("items").isEmpty());
        assertEquals(saved, series.detail(owner, id));

        var renamed = series.rename(owner, id, Long.toString(saved.version()), "面试复盘");
        var hit = JSON.parseObject(store.searchArticles(owner, "第 0 篇", 1)).getJSONArray("items").getJSONObject(0);
        assertEquals(id, hit.getLongValue("seriesId"));
        assertEquals(renamed.name(), hit.getString("seriesName"));
        var read = JSON.parseObject(store.readArticle(owner, ids.get(0), 0));
        assertEquals(id, read.getLongValue("seriesId"));
        assertEquals(renamed.name(), read.getString("seriesName"));
        assertTrue(JSON.parseObject(store.searchArticles(otherOwnerId(), "第 0 篇", 1)).getJSONArray("items").isEmpty());
        series.delete(owner, id, Long.toString(renamed.version()));
        var detached = JSON.parseObject(store.readArticle(owner, ids.get(0), 0));
        assertFalse(detached.containsKey("seriesId"));
        assertFalse(detached.containsKey("seriesName"));
        assertEquals("正文", detached.getString("bodyMarkdown"));
    }
}
