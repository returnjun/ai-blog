package daoha.top.test.http;

import com.fasterxml.jackson.databind.JsonNode;
import daoha.top.domain.studioai.StudioAiStore;
import daoha.top.domain.studioai.StudioGateway;
import daoha.top.domain.studioai.StudioGatewayStore;
import daoha.top.infrastructure.dao.IAdminUserDao;
import daoha.top.types.exception.SiteException;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.*;
import org.springframework.jdbc.core.JdbcTemplate;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT, properties={
        "personal-site.ai.tasks.worker-enabled=false", "personal-site.ai.api-key="})
class StudioGatewayHttpIT {
    private static final String BASE="/api/v1/admin/ai/gateway";
    @Autowired StudioGatewayStore store;
    @Autowired StudioAiStore chats;
    @Autowired JdbcTemplate db;
    @Autowired IAdminUserDao admins;
    @Autowired TestRestTemplate http;

    private ResponseEntity<JsonNode> get(AdminHttpFixture author) {
        return http.exchange(BASE,HttpMethod.GET,new HttpEntity<>(author.headers()),JsonNode.class);
    }

    private ResponseEntity<JsonNode> put(AdminHttpFixture author, Map<String,Object> body) {
        return http.exchange(BASE,HttpMethod.PUT,new HttpEntity<>(body,author.headers()),JsonNode.class);
    }

    @Test void credentialsAreEncryptedBoundToDestinationAndIsolatedAcrossOwners() {
        assertEquals(HttpStatus.UNAUTHORIZED,http.getForEntity(BASE, JsonNode.class).getStatusCode());
        try(var a=AdminHttpFixture.create(admins,http);var b=AdminHttpFixture.create(admins,http)) {
            String key=UUID.randomUUID().toString();
            Map<String,Object> values=new HashMap<>(Map.of("version",0,"protocol","ANTHROPIC",
                    "endpoint","https://api.anthropic.com/v1/","apiKey",key,"defaultModel","chosen","followLast",false));
            var first=put(a,values);
            assertEquals(HttpStatus.OK,first.getStatusCode());
            var view=first.getBody().path("data");
            assertEquals("https://api.anthropic.com/v1/messages",view.path("endpoint").asText());
            assertTrue(view.path("hasApiKey").asBoolean());
            assertFalse(view.has("apiKey"));
            assertFalse(first.getBody().toString().contains(key));
            assertEquals(view,get(a).getBody().path("data"));
            assertEquals(0,get(b).getBody().at("/data/version").asLong(-1));
            assertTrue(store.find(b.id()).isEmpty());
            byte[] cipher=db.queryForObject("SELECT api_key_ciphertext FROM studio_ai_gateway WHERE owner_id=?",byte[].class,a.id());
            assertFalse(new String(cipher,StandardCharsets.ISO_8859_1).contains(key));
            assertEquals(HttpStatus.CONFLICT,put(a,values).getStatusCode());
            values.put("version",1);
            values.put("apiKey","");
            values.put("defaultModel","changed");
            assertEquals(HttpStatus.OK,put(a,values).getStatusCode());
            assertTrue(key.equals(store.find(a.id()).orElseThrow().apiKey()));
            values.put("version",2);
            values.put("endpoint","http://127.0.0.1:11434");
            values.put("protocol","OLLAMA");
            assertEquals(HttpStatus.BAD_REQUEST,put(a,values).getStatusCode());
            for (String path : List.of("/models","/test")) {
                var denied=http.exchange(BASE+path,HttpMethod.POST,new HttpEntity<>(values,a.headers()),JsonNode.class);
                assertEquals(HttpStatus.BAD_REQUEST,denied.getStatusCode());
                assertFalse(denied.getBody().toString().contains(key));
            }
            values.put("clearApiKey",true);
            var cleared=put(a,values).getBody().path("data");
            assertEquals("http://127.0.0.1:11434/api/chat",cleared.path("endpoint").asText());
            assertFalse(cleared.path("hasApiKey").asBoolean(true));
            assertTrue(store.find(a.id()).orElseThrow().apiKey().isEmpty());
        }
    }

    @Test void fixedModelOverridesHistoryAndPendingWorkProtectsTheGateway() {
        try(var a=AdminHttpFixture.create(admins,http)) {
            long owner=a.id(),id=chats.create(owner).id();
            try {
                String key=UUID.randomUUID().toString();
                var turn=chats.begin(owner,id,key,"对话",List.of(),"CHAT","TECH",null,"previous");
                Map<String,Object> body=new HashMap<>(Map.of("version",0,"protocol","OPENAI","clearApiKey",true,
                        "endpoint","http://127.0.0.1:8899","defaultModel","fixed","followLast",false));
                assertEquals(HttpStatus.CONFLICT,put(a,body).getStatusCode());
                chats.finish(owner,id,key,turn.lease(),"回答",null);
                assertEquals("previous",chats.lastUsedModel(owner));
                assertEquals(HttpStatus.OK,put(a,body).getStatusCode());
                String task=UUID.randomUUID().toString();
                var request=Map.of("requestId",task,"content","你好","action","AUTO","mediaIds",List.of());
                var queued=http.exchange("/api/v1/admin/ai/conversations/"+id+"/tasks",HttpMethod.POST,
                        new HttpEntity<>(request,a.headers()),JsonNode.class);
                assertEquals(HttpStatus.ACCEPTED,queued.getStatusCode(),() -> queued.getBody().toString());
                assertEquals("fixed",chats.storedModel(owner,id,task));
                body.put("version",1);
                assertEquals(HttpStatus.CONFLICT,put(a,body).getStatusCode());
            } finally { db.update("DELETE FROM studio_ai_conversation WHERE owner_id=?",owner); }
        }
    }

    @Test void endpointNormalizationPreservesPrefixesAndRejectsUnsafeInput() {
        assertEquals("https://example.org/proxy/v1/chat/completions",
                StudioGateway.endpointFor("https://example.org/proxy/v1/", "OPENAI"));
        assertEquals("http://[::1]:11434/api/chat",StudioGateway.endpointFor("http://[::1]:11434", "OLLAMA"));
        for (String address : List.of("file:///tmp", "https://user:pass@host/", "https://host/?token=foo",
                "https://host/#fragment","http://example.org","http://169.254.169.254","https://host/../secret",
                "https://host:66666", "https://host/v1/messages", "https://host/v1/..", "https://host/./v1")) {
            assertThrows(SiteException.class, () -> StudioGateway.endpointFor(address,"OPENAI"), address);
        }
    }
}
