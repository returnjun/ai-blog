package daoha.top.test.http;

import daoha.top.domain.studioai.StudioAgent;

import daoha.top.domain.content.model.entity.ManagedArticle;
import daoha.top.domain.content.service.ArticleManagementService;
import daoha.top.domain.media.service.MediaLibraryService;
import daoha.top.domain.publication.model.valobj.PublicationAction;
import daoha.top.domain.studioai.StudioAgentWriter;
import daoha.top.infrastructure.dao.IAdminUserDao;
import daoha.top.types.exception.SiteException;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.Set;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "personal-site.ai.tasks.worker-enabled=false")
class StudioAgentWriterIT {
    @Autowired StudioAgentWriter writer;
    @Autowired ArticleManagementService articles;
    @Autowired MediaLibraryService media;
    @Autowired TransactionTemplate transactions;
    @Autowired IAdminUserDao admins;
    @Autowired JdbcTemplate db;
    @Autowired TestRestTemplate http;

    @Test void conversationContextRoundTripsThroughMySqlWithoutObjectReferences() {
        List<Long> empty=List.of();
        for (var state: List.of(new StudioAgent.State("",1L,0,empty,empty,empty),
                new StudioAgent.State("把刚才那篇发布",null,null,List.of(7L,9L),empty,empty))) {
            String stored=db.queryForObject("SELECT CAST(? AS JSON)",String.class,state.json());
            assertNotNull(stored);
            assertFalse(stored.contains("$ref"));
            assertEquals(state,StudioAgent.State.read(stored));
        }
    }

    private long upload(long owner) throws Exception {
        var bytes = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(2, 2, BufferedImage.TYPE_INT_RGB), "png", bytes);
        return media.upload(owner, "邮筒.png", new ByteArrayInputStream(bytes.toByteArray())).id();
    }

    private void clean(long owner, long... images) {
        db.update("DELETE FROM article WHERE owner_id=?", owner);
        for (long id : images) media.delete(owner, id);
    }

    private int get(String path) {
        return http.getForEntity(path, byte[].class).getStatusCode().value();
    }

    private LocalDate publication(ManagedArticle article) {
        return article.publishedAt().atZone(ZoneId.of("Asia/Shanghai")).toLocalDate();
    }

    @Test void privateDraftAndPublicReleaseUseTheSameArticleAndRequireEveryImage() throws Exception {
        try (var author = AdminHttpFixture.create(admins, http)) {
            long owner = author.id(), first = upload(owner), second = upload(owner), unrelated = upload(owner);
            try {
                var draft = writer.apply(owner, "create_draft", Map.of("title","图文","bodyMarkdown","正文\n\n![图二](attachment:2)"),
                        List.of(first,second), Set.of());
                assertEquals("PRIVATE", draft.content().visibility());
                assertEquals("DRAFT", draft.status());
                assertEquals(first, draft.content().coverMediaId());
                assertTrue(draft.content().bodyMarkdown().contains("![图二](/media/" + second + "#image)"));
                assertTrue(draft.content().bodyMarkdown().contains("![配图 1](/media/" + first + "#image)"));
                String url = "/api/v1/articles/" + draft.content().slug();
                assertEquals(404, get(url));
                var release = Map.<String,Object>of("articleId",draft.id(),"version",draft.version(),"publishedDate","2024-03-15");
                var denied = assertThrows(StudioAgentWriter.MediaQuestion.class,
                        () -> writer.apply(owner, "publish_existing", release, List.of(), Set.of(first)));
                assertEquals(List.of(second),denied.ids());
                assertTrue(denied.getMessage().contains("#" + second));
                assertEquals(404, get("/media/" + first));
                assertEquals(404, get("/media/" + second));
                assertEquals(draft, articles.detail(owner,draft.id()));
                var published = writer.apply(owner, "publish_existing", release, List.of(), Set.of(first,second,unrelated));
                assertEquals(draft.id(), published.id());
                assertEquals(draft.version() + 1, published.version());
                assertEquals(LocalDate.of(2024,3,15), publication(published));
                assertEquals(200, get(url));
                assertEquals(200, get("/media/" + first));
                assertEquals(200, get("/media/" + second));
                assertEquals(404, get("/media/" + unrelated));
                assertThrows(SiteException.class, () -> writer.apply(owner, "publish_existing",
                        Map.of("articleId",draft.id(),"version",published.version()), List.of(), Set.of()));
                var offline = articles.transition(owner,published.id(),published.version(),PublicationAction.OFFLINE);
                var online = writer.apply(owner, "publish_existing",
                        Map.of("articleId",offline.id(),"version",offline.version()), List.of(), Set.of());
                assertEquals(published.publishedAt(), online.publishedAt());
                assertEquals(online.id(), published.id());
                assertEquals(0, db.queryForObject("SELECT COUNT(*) FROM studio_article_review WHERE owner_id=?", Integer.class, owner));
            } finally { clean(owner, first, second, unrelated); }
        }
    }

    @Test void publishEditRestoreAndChangeVisibilityKeepTheOriginalIdAndHistory() {
        try (var author = AdminHttpFixture.create(admins, http); var other = AdminHttpFixture.create(admins, http)) {
            long owner = author.id();
            try {
                var live = writer.apply(owner, "publish_article", Map.of("title","原稿","bodyMarkdown","起初的句子",
                        "articleType","LIFE","tags",List.of("生活"),"contentDate","2024-03-03","publishedDate","2024-03-08"),
                        List.of(),Set.of());
                assertEquals(1, live.version());
                assertEquals("PUBLIC", live.content().visibility());
                assertEquals(LocalDate.of(2024,3,3), live.content().contentDate());
                assertEquals(LocalDate.of(2024,3,8), publication(live));
                var update = Map.<String,Object>of("articleId",live.id(),"version",live.version(),
                        "findText","起初","replaceWith","改后");
                assertThrows(SiteException.class, () -> writer.apply(other.id(),"update_article",update,List.of(),Set.of()));
                var edited = writer.apply(owner,"update_article",update,List.of(),Set.of());
                assertEquals("改后的句子",edited.content().bodyMarkdown());
                assertThrows(SiteException.class, () -> writer.apply(owner,"update_article",update,List.of(),Set.of()));
                var restored = writer.apply(owner,"restore_article",Map.of("articleId",edited.id(),"version",edited.version(),
                        "restoreVersion",live.version()),List.of(),Set.of());
                assertEquals(live.content(), restored.content());
                assertEquals(live.id(), restored.id());
                var hidden = writer.apply(owner,"change_visibility",Map.of("articleId",live.id(),"version",restored.version(),
                        "visibility","PRIVATE"),List.of(),Set.of());
                assertEquals("PUBLISHED", hidden.status());
                assertEquals(404, get("/api/v1/articles/" + live.content().slug()));
                var privateRestore = writer.apply(owner,"restore_article",Map.of("articleId",hidden.id(),"version",hidden.version(),
                        "restoreVersion",edited.version()),List.of(),Set.of());
                assertEquals(edited.content().bodyMarkdown(),privateRestore.content().bodyMarkdown());
                assertEquals("PRIVATE",privateRestore.content().visibility());
                assertEquals(404, get("/api/v1/articles/" + live.content().slug()));
                assertEquals(4, db.queryForObject("SELECT COUNT(*) FROM article_revision WHERE article_id=?", Integer.class, live.id()));
            } finally { clean(owner); }
        }
    }

    @Test void failedOrUnapprovedTurnsDoNotLeaveArticlesOrExposeFiles() throws Exception {
        try (var author = AdminHttpFixture.create(admins, http)) {
            long owner = author.id(), file = upload(owner);
            try {
                var data = Map.<String,Object>of("title","配图","bodyMarkdown","正文");
                assertThrows(StudioAgentWriter.MediaQuestion.class, () -> writer.apply(owner,"publish_article",data,List.of(file),Set.of()));
                assertThrows(SiteException.class, () -> writer.apply(owner,"publish_article",
                        Map.of("title","越权","bodyMarkdown","![](/media/" + file + "#image)"),List.of(),Set.of(file)));
                assertThrows(SiteException.class, () -> writer.apply(owner,"publish_article",
                        Map.of("title","未绑定","bodyMarkdown","![图](attachment:2)"),List.of(file),Set.of(file)));
                assertThrows(SiteException.class, () -> writer.apply(owner,"publish_article",
                        Map.of("title","未来","bodyMarkdown","正文","publishedDate","2999-01-01"),List.of(),Set.of()));
                transactions.executeWithoutResult(transaction -> {
                    var live = writer.apply(owner,"publish_article",data,List.of(file),Set.of(file));
                    assertTrue(live.published());
                    transaction.setRollbackOnly();
                });
                assertEquals(0, db.queryForObject("SELECT COUNT(*) FROM article WHERE owner_id=?", Integer.class, owner));
                assertEquals(404, get("/media/" + file));
                var live = writer.apply(owner,"publish_article",data,List.of(),Set.of());
                var insert = Map.<String,Object>of("articleId",live.id(),"version",live.version(),"mediaId",file);
                assertThrows(StudioAgentWriter.MediaQuestion.class, () -> writer.apply(owner,"insert_image",insert,List.of(),Set.of()));
                assertEquals(live, articles.detail(owner,live.id()));
                var updated = writer.apply(owner,"insert_image",insert,List.of(),Set.of(file));
                assertTrue(updated.content().bodyMarkdown().contains("/media/" + file + "#image"));
                assertEquals(200, get("/media/" + file));
            } finally { clean(owner, file); }
        }
    }
}
