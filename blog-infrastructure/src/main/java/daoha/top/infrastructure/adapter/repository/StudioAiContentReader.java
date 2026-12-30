package daoha.top.infrastructure.adapter.repository;

import com.alibaba.fastjson.JSON;
import daoha.top.types.exception.SiteException;
import org.springframework.jdbc.core.JdbcTemplate;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.LinkedHashMap;
import java.util.Map;

/** Reads the author's documents without publishing their contents or changing their state. */
final class StudioAiContentReader {
    private static final int PAGE_SIZE = 12;
    private static final int CHUNK_SIZE = 4000;

    record Source(String select, String publicPath) {}
    static final Source ARTICLES = new Source("""
            SELECT a.id, slug, title, summary, body_markdown, article_type AS kind, tags AS labels,
                   status, visibility, deleted_at, version, NULL AS repository_url, NULL AS demo_url,
                   content_date, DATE(DATE_ADD(published_at, INTERVAL 8 HOUR)) AS published_date,
                   s.id AS series_id, s.name AS series_name,
                   NULL AS media_id, NULL AS featured_rank, NULL AS sort_order, NULL AS entry_url,
                   NULL AS published_at, NULL AS draft_published_at
            FROM article a LEFT JOIN article_series s ON s.id = a.series_id AND s.owner_id = a.owner_id
            WHERE a.owner_id = ?
            """, "/articles/");
    static final Source PROJECTS = new Source("""
            SELECT id, slug, name AS title, summary, body_markdown, development_stage AS kind, tech_stack AS labels,
                   status, 'PUBLIC' AS visibility, deleted_at, version, repository_url, demo_url,
                   NULL AS content_date, NULL AS published_date, NULL AS series_id, NULL AS series_name,
                   cover_media_id AS media_id, featured_rank, sort_order, NULL AS entry_url, published_at, draft_published_at
            FROM project WHERE owner_id = ?
            """, "/projects/");
    static final Source TOOLS = new Source("""
            SELECT id, slug, name AS title, NULL AS summary, description AS body_markdown,
                   NULL AS kind, NULL AS labels, status, visibility, deleted_at, version,
                   NULL AS repository_url, NULL AS demo_url, NULL AS content_date, NULL AS published_date,
                   NULL AS series_id, NULL AS series_name, icon_media_id AS media_id,
                   NULL AS featured_rank, sort_order, entry_url, published_at, draft_published_at
            FROM tool_catalog WHERE owner_id = ?
            """, "/tools/");

    private static final String META = """
            id, slug, title, summary, kind, labels, status, visibility, deleted_at IS NOT NULL AS in_trash,
            version, repository_url, demo_url, content_date, published_date, series_id, series_name,
            media_id, featured_rank, sort_order, entry_url, published_at, draft_published_at
            """;
    private final JdbcTemplate db;

    StudioAiContentReader(JdbcTemplate db) { this.db = db; }

    String search(Source source, long owner, String query, int page) {
        if (page < 1) throw SiteException.invalid("页码从 1 开始");
        String keyword = query == null ? "" : query.strip();
        if (keyword.codePointCount(0, keyword.length()) > 500) throw SiteException.invalid("检索词过长");
        long offset = ((long) page - 1) * PAGE_SIZE;
        String sql = "SELECT " + META + " FROM (" + source.select() + ") d WHERE ? = '' OR "
                + "LOCATE(?, CONCAT_WS(' ', title, slug, summary, kind, labels) COLLATE utf8mb4_0900_ai_ci) > 0 OR "
                + "LOCATE(?, body_markdown COLLATE utf8mb4_0900_ai_ci) > 0 ORDER BY id LIMIT ? OFFSET ?";
        var rows = db.query(sql, (rs, n) -> metadata(source, rs), owner, keyword, keyword, keyword, PAGE_SIZE + 1, offset);
        boolean more = rows.size() > PAGE_SIZE;
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("page", page);
        result.put("items", more ? rows.subList(0, PAGE_SIZE) : rows);
        result.put("hasMore", more);
        if (more) result.put("nextPage", (long) page + 1);
        return JSON.toJSONString(result);
    }

    String read(Source source, long owner, long id, int offset) {
        if (offset < 0) throw SiteException.invalid("正文偏移不能为负数");
        String sql = "SELECT " + META + ", CHAR_LENGTH(body_markdown) AS total_chars, "
                + "SUBSTRING(body_markdown, ?, ?) AS chunk FROM (" + source.select() + ") d WHERE id = ?";
        var rows = db.query(sql, (rs, n) -> {
            var result = metadata(source, rs);
            long length = rs.getLong("total_chars");
            long end = Math.min((long) offset + CHUNK_SIZE, length);
            result.put("offset", offset);
            result.put("totalChars", length);
            result.put("bodyMarkdown", rs.getString("chunk"));
            result.put("hasMore", end < length);
            if (end < length) result.put("nextOffset", end);
            return result;
        }, (long) offset + 1, CHUNK_SIZE, owner, id);
        if (rows.isEmpty()) throw SiteException.notFound("内容不存在");
        return JSON.toJSONString(rows.get(0));
    }

    private Map<String, Object> metadata(Source source, ResultSet rs) throws SQLException {
        var item = new LinkedHashMap<String, Object>();
        boolean article = source == ARTICLES;
        item.put("id", rs.getLong("id"));
        String slug = rs.getString("slug");
        String status = rs.getString("status");
        String visibility = rs.getString("visibility");
        boolean inTrash = rs.getBoolean("in_trash");
        item.put("slug", slug);
        item.put(article ? "title" : "name", rs.getString("title"));
        if (source != TOOLS) {
            item.put("summary", rs.getString("summary"));
            item.put(article ? "articleType" : "developmentStage", rs.getString("kind"));
            item.put(article ? "tags" : "techStack", JSON.parseArray(rs.getString("labels"), String.class));
        }
        item.put("version", rs.getInt("version"));
        item.put("status", status);
        if (article) {
            Long seriesId = rs.getObject("series_id", Long.class);
            if (seriesId != null) {
                item.put("seriesId", seriesId);
                item.put("seriesName", rs.getString("series_name"));
            }
            item.put("visibility", visibility);
            item.put("contentDate",rs.getString("content_date"));
            item.put("publishedDate",rs.getString("published_date"));
        }
        item.put("inTrash", inTrash);
        if (!inTrash && status.equals("PUBLISHED") && visibility.equals("PUBLIC"))
            item.put("publicUrl", source == TOOLS ? rs.getString("entry_url") : source.publicPath() + slug);
        if (!article) {
            item.put("sortOrder",rs.getInt("sort_order"));
            item.put(source == TOOLS ? "iconMediaId":"coverMediaId",rs.getObject("media_id",Long.class));
            item.put("publishedAt",beijingTime(rs,"published_at"));
            item.put("draftPublishedAt",beijingTime(rs,"draft_published_at"));
        }
        if (source == PROJECTS) {
            item.put("featuredRank",rs.getObject("featured_rank",Integer.class));
            item.put("repositoryUrl", rs.getString("repository_url"));
            item.put("demoUrl", rs.getString("demo_url"));
        } else if (source == TOOLS) {
            item.put("entryUrl", rs.getString("entry_url"));
            item.put("visibility", visibility);
        }
        return item;
    }

    private static String beijingTime(ResultSet rs,String column) throws SQLException {
        var time=rs.getObject(column,java.time.LocalDateTime.class);
        return time==null?null:time.atOffset(java.time.ZoneOffset.UTC).withOffsetSameInstant(java.time.ZoneOffset.ofHours(8)).toString();
    }
}
