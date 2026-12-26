package daoha.top.test.http;

import com.fasterxml.jackson.databind.JsonNode;
import daoha.top.infrastructure.dao.IAdminUserDao;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.*;
import org.springframework.jdbc.core.JdbcTemplate;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.http.HttpMethod.*;

/** 真实登录、HTTP 和 MySQL，验证公开名单、并发写入、版本和站主边界。 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class FriendLinkHttpIT {
    private static final String PUBLIC = "/api/v1/friend-links", ADMIN = "/api/v1/admin/friend-links";
    private final String base = "https://" + UUID.randomUUID() + ".example";
    @Autowired TestRestTemplate http;
    @Autowired IAdminUserDao admins;
    @Autowired JdbcTemplate db;
    private AdminHttpFixture owner;

    @BeforeEach void login() { owner = AdminHttpFixture.create(admins, http); }

    @AfterEach void cleanup() {
        if (owner != null) {
            db.update("DELETE FROM friend_link WHERE owner_id=?", owner.id());
            owner.close();
        }
    }

    @Test void onlyVisibleLinksArePublicInDisplayOrderAndChangesTakeEffectImmediately() {
        var first = ok(request(POST, ADMIN, Map.of("name", "  山间手记  ", "url", base)));
        assertEquals(1, first.path("version").asLong());
        assertEquals("山间手记", first.path("name").asText());
        assertEquals("", first.path("description").asText());
        assertTrue(first.path("visible").asBoolean());
        assertEquals(0, first.path("sortOrder").asInt(-1));
        ok(request(POST, ADMIN, form("雪天", "/Snow", 8, true, 0)));
        ok(request(POST, ADMIN, form("河岸", "/snow", 8, true, 0)));
        var hidden = ok(request(POST, ADMIN, form("明信片", "/post", 2, false, 0)));
        assertEquals(List.of("山间手记", "雪天", "河岸"), published());
        var owned = ok(request(GET, ADMIN, null));
        assertEquals(4, owned.size());
        assertEquals(hidden, owned.get(1));
        long id = hidden.path("id").asLong();
        String path = ADMIN + "/" + id;
        var next = ok(request(PUT, path, form("寄来明信片", "/中文?a=%2F#Here", 2, true, 1)));
        assertEquals(base + "/中文?a=%2F#Here", next.path("url").asText());
        assertEquals(2, next.path("version").asLong());
        assertEquals(List.of("山间手记", "寄来明信片", "雪天", "河岸"), published());
        assertEquals(HttpStatus.CONFLICT, request(PUT, path, form("旧版本", "/old", 0, false, 1)).getStatusCode());
        assertEquals(HttpStatus.CONFLICT, request(DELETE, path + "?version=1", null).getStatusCode());
        assertEquals(next, ok(request(GET, ADMIN, null)).get(1));
        ok(request(PUT, path, form("寄来明信片", "/post", 0, false, 2)));
        assertEquals(List.of("山间手记", "雪天", "河岸"), published());
        ok(request(DELETE, path + "?version=3", null));
        assertEquals(0, db.queryForObject("SELECT COUNT(*) FROM friend_link WHERE id=?", Integer.class, id));
        assertEquals(4, db.queryForObject("""
                SELECT COUNT(*) FROM studio_activity WHERE owner_id=? AND resource_id=?
                AND action IN ('FRIEND_LINK_CREATE','FRIEND_LINK_EDIT','FRIEND_LINK_DELETE')
                """, Integer.class, owner.id(), id));
    }

    @Test void onlyCurrentOwnerCanReadOrChangeHiddenLinks() {
        assertEquals(HttpStatus.UNAUTHORIZED, http.getForEntity(ADMIN, JsonNode.class).getStatusCode());
        var input = form("未公开", "/later", 5, false, 0);
        var headers = owner.headers();
        headers.remove("X-Blog-Request");
        assertEquals(HttpStatus.FORBIDDEN,
                http.postForEntity(ADMIN, new HttpEntity<>(input, headers), JsonNode.class).getStatusCode());
        var link = ok(request(POST, ADMIN, input));
        var path = ADMIN + "/" + link.path("id").asLong();
        try (var other = AdminHttpFixture.create(admins, http)) {
            assertTrue(ok(http.exchange(ADMIN, GET, new HttpEntity<>(other.headers()), JsonNode.class)).isEmpty());
            assertEquals(HttpStatus.NOT_FOUND, http.exchange(path, PUT,
                    new HttpEntity<>(form("改名", "/changed", 0, true, 1), other.headers()), JsonNode.class).getStatusCode());
            assertEquals(HttpStatus.NOT_FOUND, http.exchange(path + "?version=1", DELETE,
                    new HttpEntity<>(other.headers()), JsonNode.class).getStatusCode());
        }
        assertEquals(link, ok(request(GET, ADMIN, null)).get(0));
        assertTrue(published().isEmpty());
    }

    @Test void invalidFieldsCannotCreateOrAccidentallyRevealLinks() {
        for (String url : List.of("", "/about", "//a.example", "javascript:void(0)", "ftp://a.example/",
                "https://user:pass@a.example/", "https://a.example:99999", "https://a.example:/",
                "http://a.example\\b", base + "/" + "a".repeat(1000))) {
            assertEquals(HttpStatus.BAD_REQUEST,
                    request(POST, ADMIN, Map.of("name", "网站", "url", url)).getStatusCode(), url);
        }
        for (var input : List.of(form("　", "", 0, true, 0), form("长".repeat(61), "", 0, true, 0),
                form("排序", "", -1, true, 0), form("排序", "", 10000, true, 0),
                Map.of("name", "测试", "url", base, "description", "长".repeat(161)))) {
            assertEquals(HttpStatus.BAD_REQUEST, request(POST, ADMIN, input).getStatusCode());
        }
        assertTrue(ok(request(GET, ADMIN, null)).isEmpty());
        var hidden = ok(request(POST, ADMIN, form("未公开", "", 10, false, 0)));
        String path = ADMIN + "/" + hidden.path("id").asLong();
        assertEquals(HttpStatus.BAD_REQUEST, request(PUT, path, Map.of("name", "更新", "url", base,
                "sortOrder", 10, "version", 1)).getStatusCode());
        assertEquals(hidden, ok(request(GET, ADMIN, null)).get(0));
        assertTrue(published().isEmpty());
    }

    @Test void simultaneousSubmissionsCannotDuplicateAddressOrOverwriteAnotherLink() throws Exception {
        var executor = Executors.newFixedThreadPool(2);
        try {
            Callable<Integer> add = () -> request(POST, ADMIN, form("新站", "", 0, false, 0)).getStatusCode().value();
            Callable<Integer> alternate = () -> request(POST, ADMIN, Map.of(
                    "name", "另一名字", "url", base.toUpperCase(java.util.Locale.ROOT) + ":443/")).getStatusCode().value();
            var responses = executor.invokeAll(List.of(add, alternate));
            int a = responses.get(0).get(), b = responses.get(1).get();
            assertEquals(200, Math.min(a, b));
            assertEquals(409, Math.max(a, b));
        } finally {
            executor.shutdownNow();
        }
        var list = ok(request(GET, ADMIN, null));
        assertEquals(1, list.size());
        assertEquals(base, list.get(0).path("url").asText());
        var other = ok(request(POST, ADMIN, form("另一站", "/other", 1, false, 0)));
        assertEquals(HttpStatus.CONFLICT, request(PUT, ADMIN + "/" + other.path("id").asLong(),
                form("另一站", "", 1, true, 1)).getStatusCode());
        assertEquals(other, ok(request(GET, ADMIN, null)).get(1));
    }

    private Map<String, Object> form(String name, String path, int sortOrder, boolean visible, long version) {
        return Map.of("name", name, "url", base + path, "description", "第一行\n第二行", "sortOrder", sortOrder,
                "visible", visible, "version", version);
    }

    private List<String> published() {
        var response = http.getForEntity(PUBLIC, JsonNode.class);
        assertEquals("no-store", response.getHeaders().getCacheControl());
        var names = new ArrayList<String>();
        for (var item : ok(response)) {
            assertEquals(3, item.size());
            assertTrue(item.has("name") && item.has("url") && item.has("description"));
            if (item.path("url").asText().startsWith(base)) names.add(item.path("name").asText());
        }
        return names;
    }

    private ResponseEntity<JsonNode> request(HttpMethod method, String path, Object body) {
        return http.exchange(path, method, new HttpEntity<>(body, owner.headers()), JsonNode.class);
    }

    private static JsonNode ok(ResponseEntity<JsonNode> response) {
        assertEquals(HttpStatus.OK, response.getStatusCode(), () -> String.valueOf(response.getBody()));
        assertNotNull(response.getBody());
        assertEquals("0000", response.getBody().path("code").asText());
        return response.getBody().path("data");
    }
}
