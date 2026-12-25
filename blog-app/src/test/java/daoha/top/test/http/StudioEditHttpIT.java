package daoha.top.test.http;

import com.fasterxml.jackson.databind.JsonNode;
import daoha.top.domain.content.model.valobj.ArticleContent;
import daoha.top.domain.content.service.ArticleManagementService;
import daoha.top.domain.media.service.MediaLibraryService;
import daoha.top.domain.publication.model.valobj.PublicationAction;
import daoha.top.infrastructure.dao.IAdminUserDao;
import java.awt.image.BufferedImage;
import java.io.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.*;
import org.springframework.jdbc.core.JdbcTemplate;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties="personal-site.ai.tasks.worker-enabled=false")
class StudioEditHttpIT {
    private static final String BASE="/api/v1/admin/ai/reviews";
    @Autowired TestRestTemplate http;
    @Autowired IAdminUserDao admins;
    @Autowired ArticleManagementService articles;
    @Autowired MediaLibraryService media;
    @Autowired JdbcTemplate db;

    private JsonNode post(AdminHttpFixture user,String path,Object body,int expected) {
        var r=http.postForEntity(path,new HttpEntity<>(body,user.headers()),JsonNode.class);
        assertEquals(expected,r.getStatusCode().value(),()->String.valueOf(r.getBody()));
        if (expected==200) assertEquals("0000",r.getBody().path("code").asText());
        return r.getBody().path("data");
    }
    private JsonNode preview(AdminHttpFixture user,String name,Map<String,?> fields,int expected) {
        return post(user,BASE,Map.of("operation",name,"fields",fields),expected);
    }
    private String url(JsonNode preview) { return BASE+"/"+preview.path("ticket").path("id").asLong(); }
    private long published(long owner) {
        var content=new ArticleContent("check-"+UUID.randomUUID(),"LIFE","原稿","摘要","第一段\n\n第二段",
                null,List.of("北京"),"PUBLIC",LocalDate.of(2025,5,5),7);
        var draft=articles.create(owner,content);
        return articles.transition(owner,draft.id(),draft.version(),PublicationAction.PUBLISH).id();
    }
    private void remove(long owner) { db.update("DELETE FROM article WHERE owner_id=?",owner); }

    @Test void previewIsPrivateAndDraftIsCreatedExactlyOnce() throws Exception {
        try(var author=AdminHttpFixture.create(admins,http); var other=AdminHttpFixture.create(admins,http)) {
            try {
                var fields=Map.of("title","来自对话","bodyMarkdown","原文");
                var p=preview(author,"create_draft",fields,200);
                assertEquals("PRIVATE",p.at("/after/visibility").asText());
                assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM article WHERE owner_id=?",Integer.class,author.id()));
                var path=url(p)+"/apply";
                assertEquals(401,http.postForEntity(path,new HttpEntity<>(Map.of(),AdminHttpFixture.writeHeaders()),JsonNode.class).getStatusCode().value());
                var bad=author.headers();
                bad.remove("X-Blog-Request");
                assertEquals(403,http.postForEntity(path,new HttpEntity<>(Map.of(),bad),JsonNode.class).getStatusCode().value());
                post(other,path,Map.of(),404);
                var first=CompletableFuture.supplyAsync(()->post(author,path,Map.of(),200));
                var second=post(author,path,Map.of(),200);
                assertEquals(first.get(8,TimeUnit.SECONDS).get("articleId"),second.get("articleId"));
                assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM article WHERE owner_id=? AND status='DRAFT' AND visibility='PRIVATE'",
                        Integer.class,author.id()));
                var cancelled=preview(author,"create_draft",fields,200);
                var response=http.exchange(url(cancelled),HttpMethod.DELETE,new HttpEntity<>(author.headers()),JsonNode.class);
                assertEquals(200,response.getStatusCode().value());
                post(author,url(cancelled)+"/apply",Map.of(),409);
                preview(author,"create_draft",Map.of("title","标题","bodyMarkdown","x","visibility","PUBLIC"),400);
            } finally { remove(author.id()); }
        }
    }

    @Test void originalSlugContentDateAndPublicationDayAreIndependentAndHistoryIsRestorable() {
        try(var author=AdminHttpFixture.create(admins,http);var other=AdminHttpFixture.create(admins,http)) {
            long id=published(author.id());
            try {
                var old=articles.detail(author.id(),id);
                var input=Map.of("articleId",id,"version",old.version(),"publishedDate","2024-07-20","tags",List.of("技术","技术"));
                preview(other,"update_article_metadata",input,404);
                preview(author,"update_article_metadata",Map.of("articleId",id,"version",old.version(),"category","","title","不应修改"),400);
                var p=preview(author,"update_article_metadata",input,200);
                assertFalse(p.path("before").has("categoryId"));
                assertFalse(p.path("after").has("categoryId"));
                assertEquals(old.publishedAt(),articles.detail(author.id(),id).publishedAt());
                post(author,url(p)+"/apply",Map.of("version",old.version()),200);
                var changed=articles.detail(author.id(),id);
                assertEquals(old.content().slug(),changed.content().slug());
                assertEquals(old.content().contentDate(),changed.content().contentDate());
                assertEquals(old.content().bodyMarkdown(),changed.content().bodyMarkdown());
                assertEquals(old.content().featuredRank(),changed.content().featuredRank());
                assertEquals(List.of("技术"),changed.content().tags());
                assertEquals(LocalDate.of(2024,7,20),changed.publishedAt().atZone(ZoneId.of("Asia/Shanghai")).toLocalDate());
                // 旧版保存的快照仍可恢复，已移除的属性不再出现在预览或新稿内。
                assertEquals(1,db.update("""
                        UPDATE article_revision SET snapshot=JSON_SET(snapshot,'$.content.categoryId',1)
                        WHERE article_id=? AND version=? AND JSON_CONTAINS_PATH(snapshot,'one','$.content.categoryId')=0
                        """,id,old.version()));
                var restore=preview(author,"restore_article",Map.of("articleId",id,"version",changed.version(),"restoreVersion",old.version()),200);
                assertFalse(restore.path("after").has("categoryId"));
                post(author,url(restore)+"/apply",Map.of("version",changed.version()),200);
                var restored=articles.detail(author.id(),id);
                assertEquals(old.content(),restored.content());
                assertEquals(old.publishedAt(),restored.publishedAt());
                assertEquals(old.version()+2,restored.version());
                assertEquals("PUBLISHED",restored.status());
                assertEquals(2,db.queryForObject("SELECT COUNT(*) FROM article_revision WHERE article_id=?",Integer.class,id));
            } finally { remove(author.id()); }
        }
    }

    @Test void legacyReviewWithOnlyRemovedFieldsCannotCreateAnEmptyRevision() {
        try(var author=AdminHttpFixture.create(admins,http)) {
            long id=published(author.id());
            try {
                var original=articles.detail(author.id(),id);
                var change=preview(author,"update_article_metadata",
                        Map.of("articleId",id,"version",original.version(),"title","改后"),200);
                assertEquals(1,db.update("""
                        UPDATE studio_article_review
                        SET proposed=JSON_SET(proposed,'$.content.title',?,'$.content.categoryId',1)
                        WHERE owner_id=? AND id=? AND state='PENDING'
                        """,original.content().title(),author.id(),change.at("/ticket/id").asLong()));
                post(author,url(change)+"/apply",Map.of("version",original.version()),400);
                assertEquals(original,articles.detail(author.id(),id));
                assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM article_revision WHERE article_id=?",Integer.class,id));
                var dismissed=http.exchange(url(change),HttpMethod.DELETE,new HttpEntity<>(author.headers()),JsonNode.class);
                assertEquals(200,dismissed.getStatusCode().value());
            } finally { remove(author.id()); }
        }
    }

    @Test void staleOrAmbiguousEditsCannotOverwriteAnotherSave() {
        try(var author=AdminHttpFixture.create(admins,http)) {
            long id=published(author.id());
            try {
                var old=articles.detail(author.id(),id);
                int v=old.version();
                preview(author,"update_article",Map.of("articleId",id,"version",v,"findText","段","replaceWith","处"),409);
                preview(author,"update_article",Map.of("articleId",id,"version",v,"slug","new-slug"),400);
                var p=preview(author,"update_article",Map.of("articleId",id,"version",v,"findText","第二段","replaceWith","新结尾"),200);
                assertEquals("第一段\n\n新结尾",p.at("/after/bodyMarkdown").asText());
                post(author,url(p)+"/apply",Map.of("version",v+1),409);
                articles.save(author.id(),id,v,old.content(),false);
                post(author,url(p)+"/apply",Map.of("version",v),409);
                assertEquals(old.content(),articles.detail(author.id(),id).content());
                var hidden=preview(author,"change_visibility",Map.of("articleId",id,"version",v+1,"visibility","PRIVATE"),200);
                post(author,url(hidden)+"/apply",Map.of("version",v+1),200);
                assertEquals("PRIVATE",articles.detail(author.id(),id).content().visibility());
                assertEquals(404,http.getForEntity("/api/v1/articles/"+old.content().slug(),String.class).getStatusCode().value());
            } finally { remove(author.id()); }
        }
    }

    @Test void publicationAndFullArticleSaveCommitOnlyTheirOwnConfirmedMedia() throws Exception {
        try (var author = AdminHttpFixture.create(admins,http)) {
            long owner = author.id();
            var png = new ByteArrayOutputStream();
            ImageIO.write(new BufferedImage(2,2,BufferedImage.TYPE_INT_RGB),"png",png);
            long cover = media.upload(owner,"封面.png",new ByteArrayInputStream(png.toByteArray())).id();
            long photo = media.upload(owner,"正文.png",new ByteArrayInputStream(png.toByteArray())).id();
            try {
                String body = "![外链](https://cdn.example.org/media/"+photo+")\n\n![外链](https://example.org/media/999999999.jpg)";
                var draft = articles.create(owner,new ArticleContent("qa-"+UUID.randomUUID(),"LIFE","原稿",null,
                        body,cover,List.of(),"PUBLIC",null,null));
                var path = "/api/v1/admin/articles/"+draft.id();
                var publish = path+"/publish";
                post(author,publish,Map.of("version",draft.version()),400);
                post(author,publish,Map.of("version",draft.version(),"publicMedia",List.of(cover,photo)),400);
                assertEquals(404,http.getForEntity("/media/"+cover,byte[].class).getStatusCode().value());
                var live = post(author,publish,Map.of("version",draft.version(),"publicMedia",List.of(cover)),200);
                assertEquals(200,http.getForEntity("/media/"+cover,byte[].class).getStatusCode().value());
                String duplicate = articles.detail(owner,published(owner)).content().slug();
                var input = new HashMap<String,Object>();
                input.put("version",draft.version());
                input.put("visibility","PUBLIC");
                input.put("articleType","LIFE");
                input.put("title","图文");
                input.put("bodyMarkdown","![照片](/media/"+photo+"#image)");
                input.put("publicMedia",List.of(photo));
                input.put("slug",draft.content().slug());
                java.util.function.IntSupplier save = () -> http.exchange(path,HttpMethod.PUT,
                        new HttpEntity<>(input,author.headers()),JsonNode.class).getStatusCode().value();
                assertEquals(409,save.getAsInt());
                input.put("version",live.get("version").asInt());
                input.put("slug",duplicate);
                assertEquals(409,save.getAsInt()); // 唯一约束在媒体变更之后触发，必须回滚。
                assertEquals(404,http.getForEntity("/media/"+photo,byte[].class).getStatusCode().value());
                assertEquals(body,articles.detail(owner,draft.id()).content().bodyMarkdown());
                input.put("slug",draft.content().slug());
                assertEquals(200,save.getAsInt());
                assertEquals(200,http.getForEntity("/media/"+photo,byte[].class).getStatusCode().value());
            } finally {
                remove(owner);
                media.delete(owner,cover);
                media.delete(owner,photo);
            }
        }
    }

    @Test void insertingAnImageRequiresConsentForExactlyThePrivateFiles() throws Exception {
        try(var author=AdminHttpFixture.create(admins,http); var other=AdminHttpFixture.create(admins,http)) {
            long id=published(author.id());
            var png=new ByteArrayOutputStream();
            ImageIO.write(new BufferedImage(2,2,BufferedImage.TYPE_INT_RGB),"png",png);
            long pic=media.upload(author.id(),"冬日邮筒.png",new ByteArrayInputStream(png.toByteArray())).id();
            long foreign=media.upload(other.id(),"他人图片.png",new ByteArrayInputStream(png.toByteArray())).id();
            try {
                int v=articles.detail(author.id(),id).version();
                preview(author,"insert_image",Map.of("articleId",id,"version",v,"mediaId",foreign),400);
                var p=preview(author,"insert_image",Map.of("articleId",id,"version",v,"mediaId",pic,
                        "afterText","第一段","alt","红邮筒"),200);
                assertEquals(pic,p.at("/expose/0/id").asLong());
                assertTrue(p.at("/after/bodyMarkdown").asText().contains("![红邮筒](/media/"+pic+"#image)"));
                post(author,url(p)+"/apply",Map.of("version",v),409);
                post(author,url(p)+"/apply",Map.of("version",v,"publicMedia",List.of(foreign)),409);
                assertEquals("PRIVATE",db.queryForObject("SELECT visibility FROM media_asset WHERE id=?",String.class,pic));
                post(author,url(p)+"/apply",Map.of("version",v,"publicMedia",List.of(pic)),200);
                assertEquals(200,http.getForEntity("/media/"+pic,byte[].class).getStatusCode().value());
                assertEquals("PRIVATE",db.queryForObject("SELECT visibility FROM media_asset WHERE id=?",String.class,foreign));
            } finally {
                remove(author.id());
                media.delete(author.id(),pic);
                media.delete(other.id(),foreign);
            }
        }
    }
}
