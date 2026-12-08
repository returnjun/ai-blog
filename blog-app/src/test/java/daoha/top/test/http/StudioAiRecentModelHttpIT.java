package daoha.top.test.http;

import com.fasterxml.jackson.databind.JsonNode;
import daoha.top.domain.studioai.StudioAiStore;
import daoha.top.infrastructure.dao.IAdminUserDao;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.*;
import org.springframework.jdbc.core.JdbcTemplate;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

/** The gateway is genuinely unconfigured here. Completion fixtures use the actual transactional MySQL repository. */
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT, properties={
        "personal-site.ai.model=integration-configured-model", "personal-site.ai.api-key="})
class StudioAiRecentModelHttpIT {
    private static final String CONFIGURED="integration-configured-model", BASE="/api/v1/admin/ai";
    @Autowired StudioAiStore store;
    @Autowired JdbcTemplate db;
    @Autowired IAdminUserDao admins;
    @Autowired TestRestTemplate http;

    private record Started(long thread,String key,String model,String token) {}
    private Started start(long owner,long thread,String model) {
        var key=UUID.randomUUID().toString();
        var turn=store.begin(owner,thread,key,"消息 "+key,List.of(),"CHAT","TECH",null,model);
        return new Started(thread,key,model,turn.lease());
    }
    private void finish(long owner,Started t) {store.finish(owner,t.thread,t.key,t.token,"回复 "+t.key,null);}
    private int messages(long thread) {
        return db.queryForObject("SELECT COUNT(*) FROM studio_ai_message WHERE conversation_id=?",Integer.class,thread);
    }
    private ResponseEntity<JsonNode> send(AdminHttpFixture author,long thread,String key,String supplied) {
        Map<String,Object> body=new HashMap<>(Map.of("requestId",key,"content","消息 "+key,
                "action","CHAT","articleType","TECH","mediaIds",List.of()));
        if(supplied!=null) body.put("model",supplied);
        return http.exchange(BASE+"/conversations/"+thread+"/messages",HttpMethod.POST,new HttpEntity<>(body,author.headers()),JsonNode.class);
    }

    @Test void preferenceFollowsTheLastCompletedAssistantAcrossOwnConversations() {
        try(var a=AdminHttpFixture.create(admins,http);var b=AdminHttpFixture.create(admins,http)) {
            long owner=a.id(), other=b.id();
            try {
                long first=store.create(owner).id(),second=store.create(owner).id(),another=store.create(other).id();
                assertNull(store.lastUsedModel(owner));
                var slow=start(owner,first,"model-alpha");
                assertNull(store.lastUsedModel(owner));
                var fast=start(owner,second,"model-beta");
                finish(owner,fast);
                assertEquals("model-beta",store.lastUsedModel(owner));
                finish(owner,slow);
                long slowAssistant=db.queryForObject("SELECT id FROM studio_ai_message WHERE conversation_id=? AND request_id=? AND role='assistant'",Long.class,first,slow.key);
                long fastAssistant=db.queryForObject("SELECT id FROM studio_ai_message WHERE conversation_id=? AND request_id=? AND role='assistant'",Long.class,second,fast.key);
                assertTrue(slowAssistant>fastAssistant);
                assertEquals("model-alpha",store.lastUsedModel(owner));

                var old=start(owner,second,"unknown-legacy");
                finish(owner,old);
                // The upgrade cannot recover which gateway actually served a legacy successful reply.
                db.update("UPDATE studio_ai_turn SET model_id=NULL WHERE conversation_id=? AND request_id=?",second,old.key);
                assertEquals("model-alpha",store.lastUsedModel(owner));
                db.update("UPDATE studio_ai_turn SET model_id='   ' WHERE conversation_id=? AND request_id=?",second,old.key);
                assertEquals("model-alpha",store.lastUsedModel(owner));
                var incomplete=start(owner,second,"model-without-assistant");
                finish(owner,incomplete);
                db.update("DELETE FROM studio_ai_message WHERE conversation_id=? AND request_id=? AND role='assistant'",second,incomplete.key);
                assertEquals("model-alpha",store.lastUsedModel(owner));
                var failed=start(owner,second,"model-failed");
                store.fail(owner,second,failed.key,failed.token);
                var running=start(owner,second,"model-still-running");
                assertEquals("model-alpha",store.lastUsedModel(owner));
                assertNull(store.lastUsedModel(other));
                finish(other,start(other,another,"model-only-for-b"));
                assertEquals("model-only-for-b",store.lastUsedModel(other));
                assertEquals("model-alpha",store.lastUsedModel(owner));

                int before=messages(second);
                var replay=send(a,second,fast.key,null);
                assertEquals(200,replay.getStatusCode().value());
                assertEquals("0000",replay.getBody().path("code").asText());
                assertEquals(before,messages(second));
                assertEquals("model-alpha",store.lastUsedModel(owner));
                assertEquals("model-beta",store.storedModel(owner,second,fast.key));
                store.fail(owner,second,running.key,running.token);
            } finally {db.update("DELETE FROM studio_ai_conversation WHERE owner_id IN (?,?)",owner,other);}
        }
    }

    @Test void automaticSelectionAndStrictExplicitSelectionSurviveAnUnavailableDirectory() {
        try(var a=AdminHttpFixture.create(admins,http)) {
            long owner=a.id(),thread=store.create(owner).id();
            try {
                assertEquals(401,http.getForEntity(BASE+"/models",JsonNode.class).getStatusCode().value());
                var unavailable=http.exchange(BASE+"/models",HttpMethod.GET,new HttpEntity<Void>(a.headers()),JsonNode.class);
                assertEquals(503,unavailable.getStatusCode().value());
                assertEquals("0503",unavailable.getBody().path("code").asText());
                String key=UUID.randomUUID().toString();
                assertEquals(503,send(a,thread,key,null).getStatusCode().value());
                assertEquals(CONFIGURED,store.storedModel(owner,thread,key));
                assertEquals("FAILED",db.queryForObject("SELECT state FROM studio_ai_turn WHERE conversation_id=? AND request_id=?",String.class,thread,key));
                assertNull(store.lastUsedModel(owner));

                var previous=start(owner,thread,"remembered-gateway-model");
                finish(owner,previous);
                String auto=UUID.randomUUID().toString();
                assertEquals(503,send(a,thread,auto,null).getStatusCode().value());
                assertEquals(previous.model,store.storedModel(owner,thread,auto));
                assertEquals(previous.model,store.lastUsedModel(owner));

                String explicit=UUID.randomUUID().toString();
                assertEquals(503,send(a,thread,explicit,"must-be-validated").getStatusCode().value());
                assertNull(store.storedModel(owner,thread,explicit));
                assertEquals(previous.model,store.lastUsedModel(owner));
            } finally {db.update("DELETE FROM studio_ai_conversation WHERE owner_id=?",owner);}
        }
    }
}
