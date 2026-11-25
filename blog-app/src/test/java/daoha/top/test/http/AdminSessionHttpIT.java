package daoha.top.test.http;

import com.fasterxml.jackson.databind.JsonNode;
import daoha.top.domain.identity.service.AdminIdentityService;
import daoha.top.infrastructure.dao.IAdminUserDao;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.*;

import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** 使用实际 HTTP、会话容器及 MySQL 验证登录、吊销和后台写请求的来源检查。 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class AdminSessionHttpIT {
    private static final String PATH = "/api/v1/admin/session";
    @Autowired private TestRestTemplate http;
    @Autowired private IAdminUserDao admins;
    @Autowired private AdminIdentityService identities;

    @Test
    void enabledAdminSignsInAndLogoutRevokesTheIssuedCookie() {
        assertEquals(HttpStatus.UNAUTHORIZED, http.getForEntity(PATH, JsonNode.class).getStatusCode());
        try (AdminHttpFixture admin = AdminHttpFixture.create(admins, http)) {
            var current = http.exchange(PATH, HttpMethod.GET, new HttpEntity<>(admin.headers()), JsonNode.class);
            assertEquals(HttpStatus.OK, current.getStatusCode());
            JsonNode profile = current.getBody().path("data");
            assertEquals(admin.id(), profile.path("id").asLong());
            assertEquals("测试站主", profile.path("nickname").asText());
            assertEquals(3, profile.size());
            assertFalse(identities.initializeIfEmpty("it-" + UUID.randomUUID(), UUID.randomUUID().toString()));
            assertEquals(HttpStatus.OK, http.exchange(PATH, HttpMethod.DELETE,
                    new HttpEntity<>(admin.headers()), JsonNode.class).getStatusCode());
            assertEquals(HttpStatus.UNAUTHORIZED, http.exchange(PATH, HttpMethod.GET,
                    new HttpEntity<>(admin.headers()), JsonNode.class).getStatusCode());
        }
    }

    @Test
    void disabledAccountInvalidatesItsExistingSession() {
        try (AdminHttpFixture admin = AdminHttpFixture.create(admins, http)) {
            admins.updateStatus(admin.id(), "DISABLED");
            var invalid = http.exchange(PATH, HttpMethod.GET, new HttpEntity<>(admin.headers()), JsonNode.class);
            assertEquals(HttpStatus.UNAUTHORIZED, invalid.getStatusCode());
            assertEquals("0401", invalid.getBody().path("code").asText());
            admins.updateStatus(admin.id(), "ENABLED");
            assertEquals(HttpStatus.UNAUTHORIZED, http.exchange(PATH, HttpMethod.GET,
                    new HttpEntity<>(admin.headers()), JsonNode.class).getStatusCode());
        }
    }

    @Test
    void loginRequiresSameOriginWriteHeaderAndValidCredentials() {
        var unknown = Map.of("username", "missing-" + UUID.randomUUID(), "password", UUID.randomUUID().toString());
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        assertEquals(HttpStatus.FORBIDDEN, http.exchange(PATH, HttpMethod.POST,
                new HttpEntity<>(unknown, headers), JsonNode.class).getStatusCode());
        headers = AdminHttpFixture.writeHeaders();
        headers.setOrigin("https://other.example");
        assertEquals(HttpStatus.FORBIDDEN, http.exchange(PATH, HttpMethod.POST,
                new HttpEntity<>(unknown, headers), JsonNode.class).getStatusCode());
        headers.remove(HttpHeaders.ORIGIN);
        var failure = http.exchange(PATH, HttpMethod.POST, new HttpEntity<>(unknown, headers), JsonNode.class);
        assertEquals(HttpStatus.UNAUTHORIZED, failure.getStatusCode());
        assertEquals("0401", failure.getBody().path("code").asText());
    }
}
