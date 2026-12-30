package daoha.top.api.dto;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/** 编辑器读取的文章，版本号会随每次成功保存或状态变更递增。 */
public record ManagedArticleDTO(long id, String slug, String articleType, String title, String summary,
        String bodyMarkdown, Long coverMediaId, List<String> tags, String visibility,
        LocalDate contentDate, Integer featuredRank, String status, int version,
        Instant createdAt, Instant updatedAt, Instant publishedAt, Instant deletedAt, Instant draftPublishedAt,
        Instant scheduledAt, boolean scheduleFailed, Long seriesId, String seriesName) {}
