package daoha.top.test.http;

import com.fasterxml.jackson.databind.JsonNode;
import daoha.top.infrastructure.dao.IAdminUserDao;
import daoha.top.domain.studioai.StudioAiStore;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;

import java.util.Map;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;

/** Real background worker, database and HTTP. A missing gateway key exercises the visible failure path. */
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties={"personal-site.ai.api-key=", "personal-site.ai.tasks.worker-enabled=true"})
@DirtiesContext(classMode=DirtiesContext.ClassMode.AFTER_CLASS)
class StudioAiTaskHttpIT {
    private static final String AI="/api/v1/admin/ai";
    @Autowired TestRestTemplate http;
    @Autowired IAdminUserDao admins;
    @Autowired JdbcTemplate db;
    @Autowired StudioAiStore store;
    private ResponseEntity<JsonNode> call(AdminHttpFixture admin,HttpMethod method,String path,Object body) {
        return http.exchange(AI+path,method,new HttpEntity<>(body,admin.headers()),JsonNode.class);
    }
    private JsonNode data(ResponseEntity<JsonNode> r,int code) {
        assertEquals(code,r.getStatusCode().value(),()->String.valueOf(r.getBody()));
        assertNotNull(r.getBody());assertEquals("0000",r.getBody().path("code").asText());
        return r.getBody().path("data");
    }
    private Map<String,Object> request(String uuid,String text) {return Map.of("requestId",uuid,"content",text,"mediaIds",java.util.List.of(),"action","PUBLISH","articleType","LIFE");}
    private long rows(String query,long id){return db.queryForObject(query,Long.class,id);}
    private JsonNode waitForFailed(AdminHttpFixture admin,String path) throws InterruptedException {
        long until=System.nanoTime()+java.util.concurrent.TimeUnit.SECONDS.toNanos(25);
        while(System.nanoTime()<until){
            JsonNode result=data(call(admin,HttpMethod.GET,path,null),200);
            if("FAILED".equals(result.path("state").asText())) return result;
            Thread.sleep(90);
        }
        throw new AssertionError("Accepted task failed to reach a terminal state");
    }
    @Test void olderFailedPublicationCanBeRecoveredFromAnotherClientWithoutSubmittingIt() throws Exception {
        try(var writer=AdminHttpFixture.create(admins,http)){
            long c=store.create(writer.id()).id();
            try {
                String k=UUID.randomUUID().toString();
                var old=store.begin(writer.id(),c,k,"以前没有发布成功的文章",java.util.List.of(),"PUBLISH","DIARY",null,"gpt-4o");
                store.fail(writer.id(),c,k,old.lease());
                db.update("UPDATE studio_ai_turn SET task_action=NULL,task_article_type=NULL,task_attempt=NULL,task_error=NULL,task_queued_at=NULL WHERE conversation_id=?",c);
                String path="/conversations/"+c+"/tasks/"+k;
                var task=data(call(writer,HttpMethod.GET,path,null),200);
                assertEquals("FAILED",task.path("state").asText());
                assertEquals("DIARY",task.path("articleType").asText());assertEquals("PUBLISH",task.path("action").asText());
                assertFalse(task.path("error").asText("").isBlank());
                var detail=data(call(writer,HttpMethod.GET,"/conversations/"+c,null),200);
                assertEquals(k,detail.path("failedTasks").get(0).path("requestId").asText());
                assertEquals(0,rows("SELECT COUNT(*) FROM article WHERE owner_id=?",writer.id()));
                assertEquals("FAILED",db.queryForObject("SELECT state FROM studio_ai_turn WHERE conversation_id=?",String.class,c));
                data(call(writer,HttpMethod.POST,path+"/retry",Map.of("attempt",task.path("attempt").asInt())),202);
                var failed=waitForFailed(writer,path);
                assertEquals(task.path("attempt").asInt()+1,failed.path("attempt").asInt());
                assertEquals(1,rows("SELECT COUNT(*) FROM studio_ai_message WHERE role='user' AND conversation_id=?",c));
            } finally {db.update("DELETE FROM studio_ai_conversation WHERE id=?",c);}
        }
    }
    @Test void acceptedFirstTurnSurvivesClientDepartureReportsFailureAndRetriesOnlyWhenRequested() throws Exception {
        try(var writer=AdminHttpFixture.create(admins,http);var other=AdminHttpFixture.create(admins,http)){
            String key=UUID.randomUUID().toString();
            try {
                var input=request(key,"一篇只用于失败路径验收的生活随笔");
                var receipt=data(call(writer,HttpMethod.POST,"/tasks",input),202);
                long c=receipt.path("conversationId").asLong(); assertTrue(c>0);
                String collection="/conversations/"+c+"/tasks", item=collection+"/"+key;
                assertEquals(key,receipt.path("requestId").asText());
                assertEquals(1,rows("SELECT COUNT(*) FROM studio_ai_turn WHERE conversation_id=?",c));
                var failed=waitForFailed(writer,item);
                int attempt=failed.path("attempt").asInt();assertTrue(attempt>=1);
                assertFalse(failed.path("error").asText("").isBlank());assertEquals("PUBLISH",failed.path("action").asText());
                assertEquals(failed.path("requestId"),data(call(writer,HttpMethod.GET,"/tasks/"+key,null),200).path("requestId"));
                assertEquals(key,data(call(writer,HttpMethod.GET,"/conversations/"+c,null),200).path("latestTask").path("requestId").asText());
                assertEquals(404,call(other,HttpMethod.GET,item,null).getStatusCode().value());
                assertEquals(404,call(other,HttpMethod.GET,"/tasks/"+key,null).getStatusCode().value());
                assertEquals(401,http.getForEntity(AI+item,JsonNode.class).getStatusCode().value());
                var repeat=data(call(writer,HttpMethod.POST,"/tasks",input),202);
                assertEquals(c,repeat.path("conversationId").asLong());assertEquals(attempt,repeat.path("attempt").asInt());
                assertEquals("FAILED",repeat.path("state").asText());
                assertEquals(409,call(writer,HttpMethod.POST,"/tasks",request(key,"不同的内容不应覆盖原稿")).getStatusCode().value());
                assertEquals(404,call(other,HttpMethod.POST,item+"/retry",Map.of("attempt",attempt)).getStatusCode().value());
                data(call(writer,HttpMethod.POST,item+"/retry",Map.of("attempt",attempt)),202);
                assertEquals(attempt+1,waitForFailed(writer,item).path("attempt").asInt());
                var replay=data(call(writer,HttpMethod.POST,item+"/retry",Map.of("attempt",attempt)),202);
                assertEquals(attempt+1,replay.path("attempt").asInt());
                assertEquals(1,rows("SELECT COUNT(*) FROM studio_ai_conversation WHERE owner_id=?",writer.id()));
                assertEquals(1,rows("SELECT COUNT(*) FROM studio_ai_message WHERE role='user' AND conversation_id=?",c));
                assertEquals(0,rows("SELECT COUNT(*) FROM studio_ai_message WHERE role='assistant' AND conversation_id=?",c));
                assertEquals(0,rows("SELECT COUNT(*) FROM article WHERE owner_id=?",writer.id()));
            } finally {db.update("DELETE FROM studio_ai_conversation WHERE owner_id=?",writer.id());}
        }
    }
}
