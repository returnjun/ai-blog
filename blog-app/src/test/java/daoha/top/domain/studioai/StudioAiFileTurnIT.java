package daoha.top.domain.studioai;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import daoha.top.infrastructure.dao.IAdminUserDao;
import daoha.top.domain.media.service.MediaLibraryService;
import daoha.top.test.http.AdminHttpFixture;
import daoha.top.types.exception.SiteException;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class StudioAiFileTurnIT {
    @Autowired IAdminUserDao admins;
    @Autowired TestRestTemplate http;
    @Autowired JdbcTemplate db;
    @Autowired StudioAiStore store;
    @Autowired StudioAiAttachments files;
    @Autowired MediaLibraryService images;
    @Autowired TransactionTemplate tx;
    @Autowired ObjectMapper json;
    AdminHttpFixture author;
    long owner, conversation;

    @BeforeEach void setup() {
        author = AdminHttpFixture.create(admins,http);
        owner = author.id(); conversation = store.create(owner).id();
    }

    @AfterEach void cleanup() {
        if (author != null) {
            db.update("DELETE FROM studio_ai_attachment WHERE owner_id=?",owner);
            db.update("DELETE FROM studio_ai_conversation WHERE owner_id=?",owner);
            author.close();
        }
    }

    private StudioAiAttachments.Info upload(String name, byte[] payload) {
        return files.upload(owner,name,new ByteArrayInputStream(payload));
    }

    private ResponseEntity<JsonNode> send(long id, String key, List<Long> images, List<Long> attachments) {
        var request = Map.of("requestId",key,"content","","mediaIds",images,"attachmentIds",attachments,"action","CHAT","articleType","TECH");
        return http.exchange("/api/v1/admin/ai/conversations/" + id + "/messages",HttpMethod.POST,
                new HttpEntity<>(request,author.headers()),JsonNode.class);
    }

    private StudioAiStore.Turn begin(String key, List<Long> ids) {
        return tx.execute(status -> {
            var turn = store.begin(owner,conversation,key,"",List.of(),ids,"CHAT","TECH",null,"gpt-4o");
            for (long id : ids) files.bind(owner,conversation,id);
            return turn;
        });
    }

    @Test void filesKeepOriginalOrderOnRetryAndAreScopedToOneOwnedConversation() {
        var a=upload("记录.txt","一".getBytes(StandardCharsets.UTF_8));
        var b=upload("材料.bin",new byte[]{0,-1,12});
        var ids=List.of(b.id(),a.id());
        String key=UUID.randomUUID().toString();
        var first=begin(key,ids);
        store.fail(owner,conversation,key,first.lease());
        assertEquals(409,send(conversation,key,List.of(),List.of(a.id(),b.id())).getStatusCode().value());
        var retry=begin(key,ids);
        assertNotEquals(first.lease(),retry.lease());
        store.finish(owner,conversation,key,retry.lease(),"保留已处理的答复",null);
        var replay=send(conversation,key,List.of(),ids);
        assertEquals(200,replay.getStatusCode().value());
        var rows=replay.getBody().path("data").path("messages");
        assertEquals(2,rows.size());
        assertEquals("材料.bin",rows.get(0).path("attachments").get(0).path("name").asText());
        assertEquals(a.id(),rows.get(0).path("attachments").get(1).path("id").longValue());
        assertEquals(3,rows.get(0).path("attachments").get(0).path("size").intValue());
        assertTrue(rows.get(1).path("attachments").isArray());
        assertTrue(rows.get(1).path("attachments").isEmpty());

        long otherConversation=store.create(owner).id();
        assertEquals(404,send(otherConversation,UUID.randomUUID().toString(),List.of(),ids).getStatusCode().value());
        assertTrue(store.history(owner,otherConversation).isEmpty());
        try (var other=AdminHttpFixture.create(admins,http)) {
            var foreign=files.upload(other.id(),"另一站主.txt",new ByteArrayInputStream(new byte[]{49}));
            try {
                assertEquals(404,send(conversation,UUID.randomUUID().toString(),List.of(),List.of(foreign.id())).getStatusCode().value());
                assertEquals(2,store.history(owner,conversation).size());
                assertEquals(HttpStatus.NOT_FOUND,http.exchange("/api/v1/admin/ai/conversations/"+conversation,
                        HttpMethod.GET,new HttpEntity<>(other.headers()),JsonNode.class).getStatusCode());
            } finally { files.removePending(other.id(),foreign.id()); }
        }
    }

    @Test void combinedCountAndByteLimitsRollBackMessageAndAllFileClaims() {
        var a=upload("a.bin",new byte[6*1024*1024]);
        var b=upload("b.bin",new byte[6*1024*1024+1]);
        assertEquals(400,send(conversation,UUID.randomUUID().toString(),List.of(90L,91L,92L),
                List.of(a.id(),b.id())).getStatusCode().value());
        assertEquals(400,send(conversation,UUID.randomUUID().toString(),List.of(),List.of(a.id(),a.id())).getStatusCode().value());
        assertEquals(400,send(conversation,UUID.randomUUID().toString(),List.of(),List.of(a.id(),b.id())).getStatusCode().value());
        var c=upload("c.bin",new byte[6*1024*1024]);
        byte[] gif=Base64.getDecoder().decode("R0lGODlhAQABAIAAAAAAAP///ywAAAAAAQABAAACAUwAOw==");
        var image=images.upload(owner,"像素.gif",new ByteArrayInputStream(gif));
        try {
            assertEquals(400,send(conversation,UUID.randomUUID().toString(),List.of(image.id()),List.of(a.id(),c.id())).getStatusCode().value());
        } finally { images.delete(owner,image.id()); }
        assertTrue(store.history(owner,conversation).isEmpty());
        assertTrue(files.forConversation(owner,conversation).isEmpty());
        assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM studio_ai_turn WHERE conversation_id=?", Integer.class,conversation));
    }

    @Test void historyAndReplayUseTheLegacyDigestForRequestsWithoutFiles() {
        String key=UUID.randomUUID().toString();
        var turn=store.begin(owner,conversation,key,"legacy",List.of(),"CHAT","TECH",null,"gpt-4o");
        store.finish(owner,conversation,key,turn.lease(),"旧答复",null);
        // Persisted legacy digest for ["legacy",[],"CHAT","TECH"], independent of today's encoder.
        assertEquals("da7e4e0a662d7b74c38cda63d0f3121ca157410860df7fd5cd1f561c183d3e68",
                db.queryForObject("SELECT LOWER(HEX(payload_digest)) FROM studio_ai_turn WHERE conversation_id=?",String.class,conversation));
        db.update("UPDATE studio_ai_message SET attachment_ids=NULL WHERE conversation_id=?",conversation);
        var request=Map.of("requestId",key,"content","legacy","mediaIds",List.of(),"action","CHAT","articleType","TECH");
        var replay=http.exchange("/api/v1/admin/ai/conversations/"+conversation+"/messages",HttpMethod.POST,
                new HttpEntity<>(request,author.headers()),JsonNode.class);
        assertEquals(200,replay.getStatusCode().value());
        var rows=replay.getBody().path("data").path("messages");
        assertEquals(2,rows.size()); assertTrue(rows.get(0).path("attachments").isArray());
        assertTrue(rows.get(0).path("attachments").isEmpty()); assertEquals("旧答复",rows.get(1).path("content").asText());
    }

    private StudioAiFileContext context(StudioAiAttachments.Info... members) {
        var map = new HashMap<Long,StudioAiAttachments.Info>();
        for (var file : members) { files.bind(owner,conversation,file.id()); map.put(file.id(),file); }
        return new StudioAiFileContext(owner,files,map);
    }

    @Test void realUtf8SlicesWordTextAndNonReadableFilesAreDistinguished() throws Exception {
        String source="a".repeat(5999)+"🌞中"+"行".repeat(4700);
        var text=upload("沿途.md",source.getBytes(StandardCharsets.UTF_8));
        var doc=upload("notes.docx",wordDocument("Word里的纸飞机"));
        var bin=upload("未知格式.bin",new byte[]{0,2,-1,1});
        var malformed=upload("bad.docx",new byte[]{'P','K',3,4,22,1,11,2});
        var separate=upload("尚未发送.txt",new byte[]{55});
        var context=context(text,doc,bin,malformed);
        StringBuilder result=new StringBuilder();
        for (int offset=0;;) {
            var page=json.readTree(context.read(text.id(),offset));
            assertEquals("readable",page.path("status").textValue());
            result.append(page.path("text").textValue());
            if (!page.has("nextOffset")) break;
            int next=page.get("nextOffset").intValue(); assertTrue(next>offset); offset=next;
        }
        assertEquals(source,result.toString());
        assertTrue(json.readTree(context.read(doc.id(),0)).path("text").textValue().contains("Word里的纸飞机"));
        for (var unread : List.of(bin,malformed)) {
            var page=json.readTree(context.read(unread.id(),0));
            assertEquals("metadata_only",page.path("status").textValue()); assertFalse(page.has("text"));
        }
        assertEquals(SiteException.Kind.NOT_FOUND,assertThrows(SiteException.class,()->context.read(separate.id(),0)).kind());
        assertTrue(context.instruction("",List.of(doc.id(),bin.id())).contains("Word里的纸飞机"));
    }

    @Test void installedPdfConverterReadsTheActualTextLayer() throws Exception {
        Process probe;
        try { probe=new ProcessBuilder("pdftotext","-v").redirectError(ProcessBuilder.Redirect.DISCARD)
                .redirectOutput(ProcessBuilder.Redirect.DISCARD).start(); }
        catch (IOException missing) { Assumptions.abort("未安装可选的 pdftotext"); return; }
        try { Assumptions.assumeTrue(probe.waitFor(3,TimeUnit.SECONDS) && probe.exitValue()==0,"可选的 pdftotext 不可用"); }
        finally { if (probe.isAlive()) probe.destroyForcibly(); }
        var pdf=upload("有文本层.pdf",simplePdf());
        var result=json.readTree(context(pdf).read(pdf.id(),0));
        assertEquals("readable",result.path("status").textValue(),result::toString);
        assertTrue(result.path("text").textValue().contains("The paper plane is blue."),result::toString);
    }

    private byte[] wordDocument(String text) throws IOException {
        var out=new ByteArrayOutputStream();
        try (var word=new ZipOutputStream(out)) {
            for (var part : Map.of(
                    "[Content_Types].xml","<Types xmlns='http://schemas.openxmlformats.org/package/2006/content-types'><Override PartName='/word/document.xml' ContentType='application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml'/></Types>",
                    "_rels/.rels","<Relationships xmlns='http://schemas.openxmlformats.org/package/2006/relationships'><Relationship Id='rId1' Type='http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument' Target='word/document.xml'/></Relationships>",
                    "word/document.xml","<w:document xmlns:w='http://schemas.openxmlformats.org/wordprocessingml/2006/main'><w:body><w:p><w:r><w:t>"+text+"</w:t></w:r></w:p></w:body></w:document>").entrySet()) {
                word.putNextEntry(new ZipEntry(part.getKey())); word.write(part.getValue().getBytes(StandardCharsets.UTF_8)); word.closeEntry();
            }
        }
        return out.toByteArray();
    }

    private byte[] simplePdf() {
        String content="BT /F1 12 Tf 30 120 Td (The paper plane is blue.) Tj ET\n";
        var objects=List.of("<< /Type /Catalog /Pages 2 0 R >>", "<< /Type /Pages /Count 1 /Kids [3 0 R] >>",
                "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 250 150] /Resources << /Font << /F1 4 0 R >> >> /Contents 5 0 R >>",
                "<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>","<< /Length "+content.length()+" >>\nstream\n"+content+"endstream");
        var pdf=new StringBuilder("%PDF-1.4\n");
        var xref=new StringBuilder("0000000000 65535 f \n");
        for(int i=0;i<objects.size();i++) {
            xref.append(String.format(Locale.ROOT,"%010d 00000 n \n",pdf.length()));
            pdf.append(i+1).append(" 0 obj\n").append(objects.get(i)).append("\nendobj\n");
        }
        int start=pdf.length();
        pdf.append("xref\n0 6\n").append(xref).append("trailer\n<< /Size 6 /Root 1 0 R >>\nstartxref\n").append(start).append("\n%%EOF\n");
        return pdf.toString().getBytes(StandardCharsets.US_ASCII);
    }
}
