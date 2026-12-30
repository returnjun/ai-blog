package daoha.top.api.dto;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/**
 * 访客可见的文章详情。正文保留 Markdown，标签按文字数组返回。
 * contentDate 为内容所属日期，publishedAt 为站主可修改的文章发布时间。
 */
public record PublicArticleResponseDTO(
        Long id, String slug, String articleType, String title, String summary, String bodyMarkdown,
        Long coverMediaId, List<String> tags, LocalDate contentDate, Instant publishedAt, Instant updatedAt,
        PublicArticleSeoDTO seo, Long seriesId, String seriesName) {

    public PublicArticleResponseDTO {
        tags = List.copyOf(tags);
    }
}
