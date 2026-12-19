package daoha.top.domain.content.adapter.repository;

import daoha.top.domain.content.model.entity.ManagedArticle;
import daoha.top.domain.content.model.valobj.ArticleContent;
import java.time.Instant;
import java.util.List;

public interface IArticleHistory {
    record Snapshot(ArticleContent content, Instant publishedAt) {
        public static Snapshot of(ManagedArticle article) {
            return new Snapshot(article.content(), article.publishedAt());
        }
    }
    record Revision(int version, String title, Instant savedAt) {}
    void archive(ManagedArticle previous);
    List<Revision> revisions(long owner, long articleId, int before);
    Snapshot read(long owner, long articleId, int version);
}
