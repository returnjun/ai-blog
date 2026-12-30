package daoha.top.api.dto;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/** 公开文章列表的摘要，Markdown 正文在打开详情时获取。 */
public record PublicArticleSummaryDTO(long id, String slug, String articleType, String title, String summary,
        Long coverMediaId, List<String> tags, LocalDate contentDate, Instant publishedAt, Instant updatedAt,
        PublicArticleSeoDTO seo, Long seriesId, String seriesName) {
    public PublicArticleSummaryDTO {
        tags = List.copyOf(tags);
    }
}
