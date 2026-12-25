package daoha.top.test.http;

import com.fasterxml.jackson.databind.JsonNode;
import daoha.top.domain.content.model.valobj.ArticleContent;
import daoha.top.domain.content.service.ArticleManagementService;
import daoha.top.infrastructure.dao.IAdminUserDao;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpMethod;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.http.HttpMethod.*;

/** 独立账号通过 HTTP 写稿，核对数据库事件、工作台统计及事务边界。 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class StudioActivityHttpIT {
    private static final String ACTIVITY = "/api/v1/admin/activity";
    private static final String ARTICLES = "/api/v1/admin/articles";
    private static final ZoneId BEIJING = ZoneId.of("Asia/Shanghai");
    @Autowired TestRestTemplate http;
    @Autowired IAdminUserDao admins;
    @Autowired JdbcTemplate db;
    @Autowired ArticleManagementService articles;
    @Autowired TransactionTemplate transactions;

    private JsonNode call(AdminHttpFixture user, HttpMethod method, String url, Object body, int status) {
        var response = http.exchange(url, method, new HttpEntity<>(body, user.headers()), JsonNode.class);
        assertEquals(status, response.getStatusCode().value(), () -> url + " " + response.getBody());
        if (status == 200) assertEquals("0000", response.getBody().path("code").asText());
        return response.getBody().path("data");
    }

    private JsonNode get(AdminHttpFixture user, String url) {
        return call(user, GET, url, null, 200);
    }

    private List<String> events(long owner) {
        return db.queryForList("SELECT action FROM studio_activity WHERE owner_id=? ORDER BY id", String.class, owner);
    }

    private void clean(long owner) {
        db.update("DELETE FROM studio_activity WHERE owner_id=?", owner);
        db.update("DELETE FROM article WHERE owner_id=?", owner);
    }

    @Test void publicMonthCountsThirtyBeijingDatesAndNeverReturnsOperationDetails() {
        String endpoint = "/api/v1/activity";
        LocalDate today = LocalDate.now(BEIJING);
        var before = http.getForObject(endpoint, JsonNode.class).path("data");
        try (var author = AdminHttpFixture.create(admins, http)) {
            try {
                var start = today.minusDays(29).atStartOfDay().minusHours(8);
                for (var time : List.of(start.minusSeconds(1), start, start.plusMinutes(1))) {
                    long id = call(author, POST, ARTICLES, Map.of("title", "不公开的标题"), 200).path("id").asLong();
                    assertEquals(1, db.update("UPDATE studio_activity SET occurred_at=? WHERE owner_id=? AND resource_id=? AND action='ARTICLE_CREATE'",
                            time, author.id(), id));
                }
                var response = http.getForEntity(endpoint + "?year=2000&owner=0", JsonNode.class);
                assertEquals(200, response.getStatusCode().value());
                var month = response.getBody().path("data");
                assertEquals(5, month.size());
                assertEquals(today.minusDays(29).toString(), month.path("startDate").asText());
                assertEquals(today.toString(), month.path("endDate").asText());
                assertEquals(30, month.path("days").size());
                long total = 0, active = 0;
                for (int i = 0; i < 30; i++) {
                    var day = month.path("days").get(i);
                    assertEquals(2, day.size());
                    assertEquals(today.minusDays(29-i).toString(), day.path("date").asText());
                    long count = day.path("count").asLong(-1);
                    assertEquals(before.path("days").get(i).path("count").asLong() + (i == 0 ? 2 : 0), count);
                    total += count;
                    if (count > 0) active++;
                }
                assertEquals(total, month.path("total").asLong());
                assertEquals(active, month.path("activeDays").asLong());
            } finally { clean(author.id()); }
        }
    }

    @Test void countsOnlyCommittedChangesAndKeepsHistoryAfterTrash() {
        assertEquals(401, http.getForEntity(ACTIVITY, JsonNode.class).getStatusCode().value());
        try (var author = AdminHttpFixture.create(admins, http); var other = AdminHttpFixture.create(admins, http)) {
            try {
                var empty = get(author, ACTIVITY);
                LocalDate today = LocalDate.parse(empty.path("today").asText());
                assertEquals(LocalDate.now(BEIJING), today);
                assertEquals(today.minusDays(364).toString(), empty.path("startDate").asText());
                assertEquals(today.toString(), empty.path("endDate").asText());
                assertEquals(0, empty.path("total").asInt(-1));
                assertTrue(empty.path("days").isArray() && empty.path("days").isEmpty());

                var draft = new HashMap<String, Object>();
                draft.put("slug", "activity-" + UUID.randomUUID());
                draft.put("articleType", "TECH");
                draft.put("visibility", "PRIVATE");
                draft.put("title", "修改记录验收");
                draft.put("bodyMarkdown", "第一稿");
                long id = call(author, POST, ARTICLES, draft, 200).path("id").asLong();
                String article = ARTICLES + "/" + id;
                draft.put("version", 0);
                draft.put("bodyMarkdown", "第二稿");
                call(author, PUT, article + "/autosave", draft, 200);
                call(author, PUT, article, draft, 409);
                call(other, POST, article + "/publish", Map.of("version", 1), 404);
                assertEquals(List.of("ARTICLE_CREATE", "ARTICLE_AUTOSAVE"), events(author.id()));
                assertTrue(events(other.id()).isEmpty());

                draft.put("version", 1);
                draft.put("bodyMarkdown", "手动改稿");
                call(author, PUT, article, draft, 200);
                call(author, POST, article + "/publish", Map.of("version", 2), 200);
                call(author, POST, article + "/trash", Map.of("version", 3), 200);
                assertEquals(5, get(author, ACTIVITY).path("total").asInt());
                call(author, POST, article + "/restore", Map.of("version", 4), 200);
                call(author, POST, article + "/offline", Map.of("version", 5), 200);

                var expected = List.of("ARTICLE_CREATE", "ARTICLE_AUTOSAVE", "ARTICLE_EDIT", "ARTICLE_PUBLISH",
                        "ARTICLE_TRASH", "ARTICLE_RESTORE", "ARTICLE_OFFLINE");
                assertEquals(expected, events(author.id()));
                assertEquals(expected.size(), db.queryForObject(
                        "SELECT COUNT(*) FROM studio_activity WHERE owner_id=? AND resource_id=?", Integer.class, author.id(), id));
                var view = get(author, ACTIVITY);
                assertEquals(expected.size(), view.path("total").asInt());
                assertEquals(1, view.path("activeDays").asInt());
                var day = view.path("days").get(0);
                assertEquals(today.toString(), day.path("date").asText());
                assertEquals(expected.size(), day.path("count").asInt());
                assertEquals(expected.stream().sorted().toList(),
                        day.path("actions").findValuesAsText("code").stream().sorted().toList());
                for (var action : day.path("actions")) {
                    assertFalse(action.path("label").asText().isBlank());
                    assertEquals(1, action.path("count").asInt());
                }
                assertEquals(0, get(other, ACTIVITY).path("total").asInt(-1));
            } finally {
                clean(author.id());
                clean(other.id());
            }
        }
    }

    @Test void separatesMidnightInBeijingAndAggregatesMultipleActionsOfOneKind() {
        try (var author = AdminHttpFixture.create(admins, http)) {
            try {
                int year = LocalDate.now(BEIJING).getYear();
                String utcDay = (year - 1) + "-12-31 ";
                // 真实业务写入，仅将当前验收账号的发生时间分别移到北京时间跨年前后。
                for (String time : List.of("15:59:59.999999", "16:00:00.000000", "16:00:00.000001")) {
                    long id = call(author, POST, ARTICLES, Map.of("title", "跨年手记"), 200).path("id").asLong();
                    assertEquals(1, db.update("UPDATE studio_activity SET occurred_at=? WHERE owner_id=? AND resource_id=? AND action='ARTICLE_CREATE'",
                            utcDay + time, author.id(), id));
                }
                var prior = get(author, ACTIVITY + "?year=" + (year - 1));
                assertEquals((year - 1) + "-01-01", prior.path("startDate").asText());
                assertEquals((year - 1) + "-12-31", prior.path("endDate").asText());
                assertEquals(1, prior.path("total").asInt());
                assertEquals((year - 1) + "-12-31", prior.path("days").get(0).path("date").asText());

                var current = get(author, ACTIVITY + "?year=" + year);
                assertEquals(year - 1, current.path("firstYear").asInt());
                assertEquals(year + "-01-01", current.path("startDate").asText());
                assertEquals(current.path("today"), current.path("endDate"));
                assertEquals(2, current.path("total").asInt());
                assertEquals(1, current.path("activeDays").asInt());
                assertEquals(1, current.path("days").size());
                var day = current.path("days").get(0);
                assertEquals(year + "-01-01", day.path("date").asText());
                assertEquals(2, day.path("count").asInt());
                assertEquals(1, day.path("actions").size());
                assertEquals("ARTICLE_CREATE", day.path("actions").get(0).path("code").asText());
                assertEquals(2, day.path("actions").get(0).path("count").asInt());
            } finally {
                clean(author.id());
            }
        }
    }

    @Test void articleAndActivityRollbackTogether() {
        try (var author = AdminHttpFixture.create(admins, http)) {
            try {
                transactions.executeWithoutResult(tx -> {
                    tx.setRollbackOnly();
                    articles.create(author.id(), new ArticleContent(null, "DIARY", "事务回滚", null, "未提交",
                            null, List.of(), "PRIVATE", null, null));
                    assertEquals(List.of("ARTICLE_CREATE"), events(author.id()));
                });
                assertEquals(0, db.queryForObject("SELECT COUNT(*) FROM article WHERE owner_id=?", Integer.class, author.id()));
                assertTrue(events(author.id()).isEmpty());
                assertEquals(0, get(author, ACTIVITY).path("total").asInt(-1));
            } finally {
                clean(author.id());
            }
        }
    }
}
