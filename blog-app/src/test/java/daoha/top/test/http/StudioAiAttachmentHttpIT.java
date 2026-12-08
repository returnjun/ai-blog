package daoha.top.test.http;

import com.fasterxml.jackson.databind.JsonNode;
import daoha.top.domain.studioai.StudioAiAttachments;
import daoha.top.domain.studioai.StudioAiStore;
import daoha.top.infrastructure.dao.IAdminUserDao;
import daoha.top.types.exception.SiteException;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.LinkedMultiValueMap;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Random;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class StudioAiAttachmentHttpIT {
    private static final String BASE = "/api/v1/admin/ai/attachments";
    @Autowired TestRestTemplate http;
    @Autowired StudioAiAttachments files;
    @Autowired StudioAiStore conversations;
    @Autowired IAdminUserDao admins;
    @Autowired JdbcTemplate db;
    @Autowired TransactionTemplate transactions;

    @Test void originalsStayInPrivateStorageAndBindingsCannotBeReassigned() {
        var bytes = ("沿途记录\n" + UUID.randomUUID()).getBytes(StandardCharsets.UTF_8);
        String filename = "冬日札记-第一封.txt";
        try (var owner = AdminHttpFixture.create(admins,http); var other = AdminHttpFixture.create(admins,http)) {
            try {
                assertEquals(401, upload(AdminHttpFixture.writeHeaders(), filename, bytes).getStatusCode().value());
                var unsafe = owner.headers();
                unsafe.remove("X-Blog-Request");
                assertEquals(403, upload(unsafe,filename,bytes).getStatusCode().value());
                var saved = ok(upload(owner.headers(),filename,bytes));
                long id = saved.path("id").asLong();
                assertTrue(id > 0);
                assertEquals(filename,saved.path("name").asText());
                assertEquals("text/plain",saved.path("mime").asText());
                assertEquals(bytes.length,saved.path("size").asInt());
                assertArrayEquals(bytes,db.queryForObject("SELECT c.bytes FROM studio_ai_attachment_chunk c JOIN studio_ai_attachment a ON a.id=c.attachment_id WHERE a.owner_id=? AND a.id=? AND c.part_no=0",byte[].class,owner.id(),id));
                assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM media_asset WHERE owner_id=?",Integer.class,owner.id()));
                assertEquals(401, download(new HttpHeaders(),id).getStatusCode().value());
                assertEquals(404, download(other.headers(),id).getStatusCode().value());
                assertEquals(404, remove(other,id).getStatusCode().value());
                var down = download(owner.headers(),id);
                assertEquals(200,down.getStatusCode().value());
                assertArrayEquals(bytes,down.getBody());
                assertEquals(MediaType.APPLICATION_OCTET_STREAM,down.getHeaders().getContentType());
                assertTrue(down.getHeaders().getContentDisposition().isAttachment());
                assertEquals(filename,down.getHeaders().getContentDisposition().getFilename());
                assertEquals("nosniff",down.getHeaders().getFirst("X-Content-Type-Options"));
                assertTrue(down.getHeaders().getCacheControl().contains("no-store"));
                assertTrue(down.getHeaders().getFirst("Content-Security-Policy").contains("sandbox"));
                assertArrayEquals(Arrays.copyOfRange(bytes,4,11),files.slice(owner.id(),id,4,7));
                assertEquals(SiteException.Kind.NOT_FOUND,assertThrows(SiteException.class,()->files.slice(other.id(),id,0,8)).kind());
                assertNotEquals(200,http.getForEntity("/api/v1/ai/attachments/"+id+"/download",byte[].class).getStatusCode().value());
                var legacy = http.getForEntity("/media/"+id,byte[].class);
                if (legacy.getStatusCode().is2xxSuccessful()) assertFalse(Arrays.equals(bytes,legacy.getBody()));

                long first = conversations.create(owner.id()).id(), second = conversations.create(owner.id()).id();
                long foreign = conversations.create(other.id()).id();
                assertEquals(SiteException.Kind.NOT_FOUND,assertThrows(SiteException.class,()->files.bind(owner.id(),foreign,id)).kind());
                assertEquals(SiteException.Kind.NOT_FOUND,assertThrows(SiteException.class,()->files.bind(other.id(),foreign,id)).kind());
                transactions.executeWithoutResult(tx->{ files.bind(owner.id(),second,id); tx.setRollbackOnly(); });
                assertTrue(files.forConversation(owner.id(),second).isEmpty());
                assertEquals(id,files.bind(owner.id(),first,id).id());
                assertEquals(id,files.bind(owner.id(),first,id).id());
                assertEquals(1,files.forConversation(owner.id(),first).size());
                assertTrue(files.forConversation(other.id(),first).isEmpty());
                assertEquals(SiteException.Kind.NOT_FOUND,assertThrows(SiteException.class,()->files.bind(owner.id(),second,id)).kind());
                assertEquals(409,remove(owner,id).getStatusCode().value());
                assertEquals(first,db.queryForObject("SELECT conversation_id FROM studio_ai_attachment WHERE id=?",Long.class,id));
                assertArrayEquals(bytes,download(owner.headers(),id).getBody());
            } finally {
                db.update("DELETE FROM studio_ai_conversation WHERE owner_id IN (?,?)",owner.id(),other.id());
            }
        }
    }

    @Test void pendingArchivesAreRemovableAndOnlyExpiredUnsentFilesAreReclaimed() {
        try (var owner = AdminHttpFixture.create(admins,http)) {
            try {
                assertEquals(400,upload(owner.headers(),"空.txt",new byte[0]).getStatusCode().value());
                assertEquals(400,upload(owner.headers(),"大文件.bin",new byte[StudioAiAttachments.MAX_BYTES+1]).getStatusCode().value());
                byte[] binary = {0,2,3,16,-1};
                var unknown = ok(upload(owner.headers(),"存档.bin",binary));
                long manual = unknown.path("id").asLong();
                assertEquals("application/octet-stream",unknown.path("mime").asText());
                assertArrayEquals(binary,download(owner.headers(),manual).getBody());
                assertEquals(200,remove(owner,manual).getStatusCode().value());
                assertEquals(404,download(owner.headers(),manual).getStatusCode().value());
                assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM studio_ai_attachment_chunk WHERE attachment_id=?",Integer.class,manual));

                long abandoned = ok(upload(owner.headers(),"未发送.bin",binary)).path("id").asLong();
                long recent = ok(upload(owner.headers(),"刚上传.bin",binary)).path("id").asLong();
                long kept = ok(upload(owner.headers(),"对话原件.bin",binary)).path("id").asLong();
                long conversation = conversations.create(owner.id()).id();
                files.bind(owner.id(),conversation,kept);
                db.update("UPDATE studio_ai_attachment SET created_at=UTC_TIMESTAMP(6)-INTERVAL 8 DAY WHERE owner_id=? AND id IN (?,?)",owner.id(),abandoned,kept);
                db.update("UPDATE studio_ai_attachment SET created_at=UTC_TIMESTAMP(6)-INTERVAL 6 DAY WHERE owner_id=? AND id=?",owner.id(),recent);
                assertTrue(files.purgeExpired()>=1);
                assertEquals(404,download(owner.headers(),abandoned).getStatusCode().value());
                assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM studio_ai_attachment_chunk WHERE attachment_id=?",Integer.class,abandoned));
                assertArrayEquals(binary,download(owner.headers(),recent).getBody());
                assertArrayEquals(binary,download(owner.headers(),kept).getBody());
            } finally {
                db.update("DELETE FROM studio_ai_conversation WHERE owner_id=?",owner.id());
            }
        }
    }

    @Test void entireTwelveMiBOriginalAndSlicesRoundTripAcrossDatabasePackets() {
        try (var owner = AdminHttpFixture.create(admins,http)) {
            byte[] bytes = new byte[StudioAiAttachments.MAX_BYTES];
            new Random(23856917).nextBytes(bytes);
            long id = ok(upload(owner.headers(),"完整十二兆.bin",bytes)).path("id").asLong();
            int chunk = 256*1024;
            var lengths = db.queryForList("SELECT OCTET_LENGTH(bytes) FROM studio_ai_attachment_chunk WHERE attachment_id=? ORDER BY part_no",Integer.class,id);
            assertEquals(48,lengths.size());
            assertTrue(lengths.stream().allMatch(n->n==chunk));
            assertArrayEquals(Arrays.copyOfRange(bytes,chunk-5,chunk+17),files.slice(owner.id(),id,chunk-5,22));
            assertArrayEquals(Arrays.copyOfRange(bytes,bytes.length-7,bytes.length),files.slice(owner.id(),id,bytes.length-7,80));
            assertArrayEquals(new byte[0],files.slice(owner.id(),id,bytes.length,55));
            assertArrayEquals(bytes,download(owner.headers(),id).getBody());
            assertEquals(200,remove(owner,id).getStatusCode().value());
            assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM studio_ai_attachment_chunk WHERE attachment_id=?",Integer.class,id));
        }
    }

    private ResponseEntity<JsonNode> upload(HttpHeaders headers, String name, byte[] bytes) {
        var resource = new ByteArrayResource(bytes) { @Override public String getFilename() { return name; } };
        var body = new LinkedMultiValueMap<String,Object>();
        body.add("file",resource);
        headers.setContentType(MediaType.MULTIPART_FORM_DATA);
        return http.exchange(BASE,HttpMethod.POST,new HttpEntity<>(body,headers),JsonNode.class);
    }
    private ResponseEntity<byte[]> download(HttpHeaders headers,long id) {
        return http.exchange(BASE+"/"+id+"/download",HttpMethod.GET,new HttpEntity<Void>(headers),byte[].class);
    }
    private ResponseEntity<JsonNode> remove(AdminHttpFixture owner,long id) {
        return http.exchange(BASE+"/"+id,HttpMethod.DELETE,new HttpEntity<Void>(owner.headers()),JsonNode.class);
    }
    private JsonNode ok(ResponseEntity<JsonNode> r) {
        assertEquals(200,r.getStatusCode().value(),()->String.valueOf(r.getBody()));
        assertEquals("0000",r.getBody().path("code").asText());
        return r.getBody().path("data");
    }
}
