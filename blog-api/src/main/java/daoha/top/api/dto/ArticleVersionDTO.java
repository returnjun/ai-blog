package daoha.top.api.dto;

import java.util.List;

/** 发布时随文章版本一同确认要转为公开的媒体。 */
public record ArticleVersionDTO(Integer version, List<Long> publicMedia) {}
