package daoha.top.test.http;

import com.fasterxml.jackson.databind.JsonNode;
import daoha.top.infrastructure.dao.IAdminUserDao;
import daoha.top.infrastructure.dao.po.AdminUserPO;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.*;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** 为真实 HTTP 用例建立独立账号，使用服务器签发的会话 Cookie。 */
public final class AdminHttpFixture implements AutoCloseable {
    private final IAdminUserDao admins;
    private final long id;
    private final String username;
    private final String cookie;

    private AdminHttpFixture(IAdminUserDao admins, long id, String username, String cookie) {
        this.admins = admins;
        this.id = id;
        this.username = username;
        this.cookie = cookie;
    }

    public static AdminHttpFixture create(IAdminUserDao dao, TestRestTemplate http) {
        return create(dao, http, UUID.randomUUID().toString());
    }

    static AdminHttpFixture create(IAdminUserDao dao, TestRestTemplate http, String password) {
        AdminUserPO row = new AdminUserPO();
        row.setUsername("http-" + UUID.randomUUID());
        row.setNickname("测试站主");
        row.setPasswordHash(new BCryptPasswordEncoder().encode(password));
        dao.insert(row);
        try {
            HttpHeaders headers = writeHeaders();
            var login = http.exchange("/api/v1/admin/session", HttpMethod.POST,
                    new HttpEntity<>(Map.of("username", row.getUsername(), "password", password), headers), JsonNode.class);
            assertEquals(HttpStatus.OK, login.getStatusCode(), () -> String.valueOf(login.getBody()));
            assertEquals(row.getId().longValue(), login.getBody().path("data").path("id").asLong());
            String setCookie = login.getHeaders().getFirst(HttpHeaders.SET_COOKIE);
            assertNotNull(setCookie);
            assertTrue(setCookie.contains("HttpOnly"));
            return new AdminHttpFixture(dao, row.getId(), row.getUsername(), setCookie.split(";", 2)[0]);
        } catch (RuntimeException | AssertionError ex) {
            dao.updateStatus(row.getId(), "DISABLED");
            dao.deleteDisabled(row.getId());
            throw ex;
        }
    }

    public static HttpHeaders writeHeaders() {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.set("X-Blog-Request", "1");
        return headers;
    }

    public long id() {
        return id;
    }

    public HttpHeaders headers() {
        HttpHeaders headers = writeHeaders();
        headers.set(HttpHeaders.COOKIE, cookie);
        return headers;
    }

    /** 调用者先清理该账号所属业务记录；核对用户名后再删除本测试创建的账号。 */
    @Override
    public void close() {
        AdminUserPO row = admins.findById(id);
        if (row != null && username.equals(row.getUsername())) {
            admins.updateStatus(id, "DISABLED");
            admins.deleteDisabled(id);
        }
    }
}
