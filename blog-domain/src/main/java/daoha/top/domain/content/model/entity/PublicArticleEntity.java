package daoha.top.domain.content.model.entity;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/**
 * 访客可以阅读的文章详情。内容日期保留作者填写的日期，发布时间指向确定的时间点。
 * 分类、封面、摘要和内容日期均可为空。
 */
public record PublicArticleEntity(
        long id,
        String slug,
        String articleType,
        String title,
        String summary,
        String bodyMarkdown,
        Long categoryId,
        Long coverMediaId,
        List<String> tags,
        LocalDate contentDate,
        Instant publishedAt) {

    public PublicArticleEntity {
        tags = List.copyOf(tags);
    }
}
