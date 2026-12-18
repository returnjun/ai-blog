package daoha.top.api.dto;

import java.time.LocalDate;
import java.util.List;

/** 写入文章的完整编辑内容。首次保存可省略地址；后续保存须附带读到的版本。 */
public record ArticleWriteDTO(String slug, String articleType, String title, String summary,
        String bodyMarkdown, Long categoryId, Long coverMediaId, List<String> tags,
        String visibility, LocalDate contentDate, Integer featuredRank, Integer version, List<Long> publicMedia,
        String publicationTime) {}
