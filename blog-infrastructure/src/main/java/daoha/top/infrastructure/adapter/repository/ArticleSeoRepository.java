package daoha.top.infrastructure.adapter.repository;

import daoha.top.domain.content.adapter.repository.IArticleSeoRepository;
import daoha.top.domain.content.model.valobj.ArticleSeo;
import daoha.top.types.exception.SiteException;
import java.util.Optional;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class ArticleSeoRepository implements IArticleSeoRepository {
    private final JdbcTemplate db;

    public ArticleSeoRepository(JdbcTemplate db) { this.db = db; }

    @Override public Optional<ArticleSeo> findOwned(long owner, long articleId) {
        return db.query("""
                SELECT s.seo_title, s.seo_description, s.cover_alt, s.no_index, s.seo_version
                FROM article a LEFT JOIN article_seo s ON s.article_id = a.id
                WHERE a.id = ? AND a.owner_id = ? AND a.deleted_at IS NULL
                """, (rs, n) -> new ArticleSeo(rs.getString("seo_title"), rs.getString("seo_description"),
                rs.getString("cover_alt"), rs.getBoolean("no_index"), rs.getLong("seo_version")),
                articleId, owner).stream().findFirst();
    }

    @Override public ArticleSeo save(long owner, long articleId, ArticleSeo input) {
        // 先锁定归属和在用状态，避免与回收、删除并发。只更新 SEO 表，不触发正文的更新时间和版本。
        var owned = db.queryForList("""
                SELECT id FROM article WHERE id = ? AND owner_id = ? AND deleted_at IS NULL FOR UPDATE
                """, Long.class, articleId, owner);
        if (owned.isEmpty()) throw SiteException.notFound("文章不存在");
        if (input.version() == 0) {
            try {
                db.update("""
                        INSERT INTO article_seo (article_id, seo_title, seo_description, cover_alt, no_index)
                        VALUES (?, ?, ?, ?, ?)
                        """, articleId, input.title(), input.description(), input.coverAlt(), input.noIndex());
            } catch (DuplicateKeyException duplicate) {
                throw conflict();
            }
        } else {
            int changed = db.update("""
                    UPDATE article_seo SET seo_title = ?, seo_description = ?, cover_alt = ?, no_index = ?,
                        seo_version = seo_version + 1, seo_updated_at = UTC_TIMESTAMP(6)
                    WHERE article_id = ? AND seo_version = ?
                    """, input.title(), input.description(), input.coverAlt(), input.noIndex(), articleId, input.version());
            if (changed != 1) throw conflict();
        }
        return new ArticleSeo(input.title(), input.description(), input.coverAlt(), input.noIndex(), input.version() + 1);
    }

    private static SiteException conflict() {
        return SiteException.conflict("搜索展示设置已修改，请重新读取后保存");
    }

    @Override public Optional<String> redirect(String oldSlug) {
        // 历史地址绑定文章编号，直接查询最新公开地址，不串联跳转。旧地址被其他文章占用时不跳转。
        return db.queryForList("""
                SELECT a.slug FROM article_public_slug h JOIN article a ON a.id = h.article_id
                WHERE h.slug = ? AND a.status = 'PUBLISHED' AND a.visibility = 'PUBLIC' AND a.deleted_at IS NULL
                  AND NOT EXISTS (SELECT 1 FROM article current_url WHERE current_url.slug = h.slug)
                """, String.class, oldSlug).stream().findFirst();
    }
}
