package daoha.top.test.http;

import com.fasterxml.jackson.databind.JsonNode;
import daoha.top.domain.media.model.entity.PhotoAlbum;
import daoha.top.domain.media.service.MediaLibraryService;
import daoha.top.domain.media.service.PhotoAlbumService;
import daoha.top.domain.studioai.StudioAgent.AlbumIntent;
import daoha.top.domain.studioai.StudioAgent.State;
import daoha.top.domain.studioai.StudioAiStore;
import daoha.top.domain.studioai.StudioAiStore.Work;
import daoha.top.domain.studioai.StudioAlbums;
import daoha.top.infrastructure.dao.IAdminUserDao;
import daoha.top.types.exception.SiteException;
import java.awt.image.BufferedImage;
import java.io.*;
import java.nio.file.Path;
import java.util.*;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import static org.junit.jupiter.api.Assertions.*;

/** 真实媒体存储、MySQL 回读、任务租约与访客 HTTP。独立账号只处理测试自己上传的照片。 */
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT)
class StudioAlbumsIT {
    @TempDir static Path uploads;
    @DynamicPropertySource static void mediaStorage(DynamicPropertyRegistry registry) {
        registry.add("personal-site.upload-dir",()->uploads.toString());
    }

    @Autowired StudioAlbums tools;
    @Autowired PhotoAlbumService albums;
    @Autowired StudioAiStore store;
    @Autowired MediaLibraryService media;
    @Autowired IAdminUserDao admins;
    @Autowired TestRestTemplate http;
    @Autowired JdbcTemplate db;
    private AdminHttpFixture author;
    private long owner,conversation;
    private State previous;

    @BeforeEach void start() {
        author=AdminHttpFixture.create(admins,http);
        owner=author.id();
        conversation=store.create(owner).id();
        previous=new State("",null,null,List.of(),List.of(),List.of());
    }
    private void clean(long user) {
        db.update("DELETE FROM studio_ai_conversation WHERE owner_id=?",user);
        db.update("DELETE FROM photo_album WHERE owner_id=?",user);
        db.update("DELETE FROM media_asset WHERE owner_id=?",user);
    }
    @AfterEach void finish() {
        if (author!=null) try (var account=author) { clean(account.id()); }
    }
    private long upload(long user,int color) throws IOException {
        var image=new BufferedImage(2,2,BufferedImage.TYPE_INT_RGB);
        image.setRGB(0,0,color);
        var bytes=new ByteArrayOutputStream();
        assertTrue(ImageIO.write(image,"png",bytes));
        return media.upload(user,color+".png",new ByteArrayInputStream(bytes.toByteArray())).id();
    }

    private Work begin(String text,List<Long> images) {
        String key=UUID.randomUUID().toString();
        var turn=store.begin(owner,conversation,key,text,images,"AUTO",null,null,"gpt-4o");
        return new Work(owner,conversation,key,text,images,List.of(),"AUTO",null,turn.model(),turn.lease());
    }
    private String reply(Work work) {
        previous=store.agentState(owner,conversation,work.requestId());
        assertNotNull(previous);
        var recent=store.recentCompleted(owner,conversation,2);
        assertEquals(work.requestId(),recent.get(1).requestId());
        return recent.get(1).content();
    }
    private String run(String text,String op,String target,Map<String,Object> fields,Long... images) {
        var work=begin(text,List.of(images));
        tools.run(work,new AlbumIntent(op,target,text,fields),previous);
        return reply(work);
    }
    private String confirm(String answer,Long... images) {
        var work=begin(answer,List.of(images));
        assertTrue(tools.confirm(work,previous));
        return reply(work);
    }
    private List<Long> ordered(long id) {
        return db.queryForList("SELECT media_id FROM photo_album_item WHERE album_id=? ORDER BY ordinal",Long.class,id);
    }

    @Test void titleDescriptionCaptionCoverAndOrderFollowRealAlbumVersions() throws IOException {
        long a=upload(owner,1), b=upload(owner,2), c=upload(owner,3);
        run("新建相册「湖畔」并加入本轮所有附图","create_album","",
                Map.of("title","湖畔","photos",List.of("ATTACHED")),a,b);
        long id=previous.album().id();
        assertEquals("PRIVATE",albums.owned(owner,id).header().visibility());
        assertTrue(run("列出我的相册","list_albums","",Map.of()).contains("湖畔"));
        run("把这个相册改名为「初夏」，简介改为「雨后」","update_album","LAST",
                Map.of("title","初夏","description","雨后"));
        run("把媒体库的照片 #"+c+" 加入相册 #"+id,"add_album_photos","#"+id,Map.of("photos",List.of("#"+c)));
        assertEquals(List.of(a,b,c),ordered(id));
        run("把这个相册的第一张照片说明改成「柳树」","set_photo_caption","LAST",Map.of("photo","第1张","caption","柳树"));
        run("删除这个相册第一张的说明","remove_album_photos","LAST",Map.of("photos",List.of("第一张")));
        assertEquals(List.of(a,b,c),ordered(id));
        run("把相册「初夏」的第二张设为封面","set_album_cover","初夏",Map.of("photo","第二张"));
        run("把这个相册里的照片 #"+c+" 移到第一位","move_album_photo","LAST",Map.of("photo","#"+c,"position","1"));
        assertEquals(List.of(c,a,b),ordered(id));
        run("把这个相册的第一张移到最后一张","move_album_photo","LAST",Map.of("photo","第一张","position","END"));
        assertEquals(List.of(a,b,c),ordered(id));
        run("把这个相册的照片按 #"+b+"、#"+c+"、#"+a+" 重新排序","reorder_album_photos","LAST",
                Map.of("photos",List.of("#"+b,"#"+c,"#"+a)));
        assertEquals(List.of(b,c,a),ordered(id));
        assertEquals(b,albums.owned(owner,id).header().coverMediaId());
        String detail=run("查看相册 #"+id,"read_album","#"+id,Map.of());
        assertTrue(detail.contains("柳树") && detail.contains("初夏") && detail.contains("雨后") && detail.contains("封面"),detail);
        run("从这个相册中移出第一张","remove_album_photos","LAST",Map.of("photos",List.of("第一张")));
        assertEquals(List.of(c,a),ordered(id));
        assertEquals(c,albums.owned(owner,id).header().coverMediaId());
        assertEquals(albums.owned(owner,id).header().version(),previous.album().version());
    }

    @Test void publicationRequiresExactConsentForEachDisclosureAndDeletionRetainsSourceFiles() throws IOException {
        long a=upload(owner,4),b=upload(owner,5);
        String prompt=run("新建公开相册「雨林」并加入照片 #"+a,"create_album","",
                Map.of("title","雨林","visibility","PUBLIC","photos",List.of("#"+a)));
        assertTrue(prompt.contains("确认公开") && prompt.contains("#"+a));
        assertTrue(albums.ownedList(owner).isEmpty());
        assertFalse(previous.modelJson().contains("publication"));
        confirm("确认公开");
        long id=previous.album().id();
        String url="/api/v1/albums/"+id;
        assertEquals(200,http.getForEntity(url+"/photos/"+a,byte[].class).getStatusCode().value());
        for (String answer:List.of("取消","确认公开")) {
            assertTrue(run("把本轮附图加入这个相册","add_album_photos","LAST",Map.of("photos",List.of("ATTACHED")),b)
                    .contains("#"+b));
            assertEquals(List.of(a),ordered(id));
            confirm(answer);
        }
        assertEquals(List.of(a,b),ordered(id));
        assertEquals(200,http.getForEntity(url+"/photos/"+b,byte[].class).getStatusCode().value());
        run("把这个相册设为私密","update_album","LAST",Map.of("visibility","PRIVATE"));
        assertEquals(404,http.getForEntity(url,JsonNode.class).getStatusCode().value());
        assertTrue(run("把这个相册设为公开","update_album","LAST",Map.of("visibility","PUBLIC")).contains("确认公开"));
        assertEquals(404,http.getForEntity(url,JsonNode.class).getStatusCode().value());
        confirm("确认公开");
        assertTrue(run("删除这个相册","delete_album","LAST",Map.of()).contains("确认删除"));
        assertEquals(200,http.getForEntity(url,JsonNode.class).getStatusCode().value());
        confirm("确认删除");
        assertTrue(albums.ownedList(owner).isEmpty());
        assertEquals(404,http.getForEntity(url,JsonNode.class).getStatusCode().value());
        assertEquals(List.of(a,b),db.queryForList(
                "SELECT id FROM media_asset WHERE owner_id=? AND visibility='PRIVATE' AND status='READY' ORDER BY id",Long.class,owner));
    }

    @Test void rejectsNegatedInventedAmbiguousPartialOrForeignRequests() throws IOException {
        long a=upload(owner,6),b=upload(owner,7);
        run("给相册「春天」提点建议","create_album","",Map.of("title","春天"));
        assertTrue(albums.ownedList(owner).isEmpty());
        run("新建相册「冬」","create_album","",Map.of("title","冬"));
        long id=previous.album().id();
        var original=albums.owned(owner,id);
        run("不要删除这个相册","delete_album","LAST",Map.of());
        assertNull(previous.album());
        run("把相册「冬」改名为「春」","update_album","冬",Map.of("title","夏"));
        run("把相册「冬」中照片 #"+a+" 的说明改为「雪景」","update_album","冬",Map.of("description","雪景"));
        run("把相册「冬」和相册「春」改名为「四季」","update_album","冬",Map.of("title","四季"));
        run("把照片 #"+a+" 和 #"+b+" 加入相册「冬」","add_album_photos","冬",Map.of("photos",List.of("#"+a)));
        run("把照片 #"+a+" 加入相册「冬」","add_album_photos","冬",Map.of("photos",List.of("#"+b)));
        try (var other=AdminHttpFixture.create(admins,http)) {
            try {
                long foreign=upload(other.id(),8);
                long album=albums.create(other.id(),new PhotoAlbum.Edit("外人","秘密","PRIVATE",null,List.of(),0L,List.of())).header().id();
                assertFalse(run("查看相册 #"+album,"read_album","#"+album,Map.of()).contains("秘密"));
                run("把照片 #"+a+" 和 #"+foreign+" 加入相册「冬」","add_album_photos","冬",Map.of("photos",List.of("#"+a,"#"+foreign)));
            } finally { clean(other.id()); }
        }
        run("新建相册「冬」","create_album","",Map.of("title","冬"));
        run("把相册「冬」改名为「初冬」","update_album","冬",Map.of("title","初冬"));
        assertEquals(original,albums.owned(owner,id));
        assertTrue(albums.ownedList(owner).stream().allMatch(a1 -> a1.title().equals("冬")));
    }

    @Test void staleReplayedOrAttachedConfirmationsCannotDeleteOrPublish() throws IOException {
        long a=upload(owner,9);
        run("新建相册「静」","create_album","",Map.of("title","静"));
        long id=previous.album().id();
        run("将这个相册设为公开","update_album","LAST",Map.of("visibility","PUBLIC"));
        var pending=previous;
        confirm("取消");
        previous=pending;
        confirm("确认公开");
        assertEquals("PRIVATE",albums.owned(owner,id).header().visibility());
        run("删除相册「静」","delete_album","静",Map.of());
        confirm("确认删除",a);
        run("删除相册「静」","delete_album","静",Map.of());
        albums.replace(owner,id,new PhotoAlbum.Edit("已编辑","","PRIVATE",null,List.of(),1L,List.of()));
        confirm("确认删除");
        assertEquals("已编辑",albums.owned(owner,id).header().title());
        var work=begin("新建相册「失效任务」",List.of());
        store.fail(owner,conversation,work.requestId(),work.lease());
        assertThrows(SiteException.class,()->tools.run(work,new AlbumIntent("create_album","",work.text(),Map.of("title","失效任务")),previous));
        assertEquals(1,albums.ownedList(owner).size());
    }
}
