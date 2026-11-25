package daoha.top.domain.content.model.entity;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/** 公开文章列表的摘要，Markdown 正文在打开详情时获取。 */
public record PublicArticleSummary(long id, String slug, String articleType, String title, String summary,
        Long categoryId, Long coverMediaId, List<String> tags, LocalDate contentDate, Instant publishedAt) {
    public PublicArticleSummary {
        tags = List.copyOf(tags);
    }
}
