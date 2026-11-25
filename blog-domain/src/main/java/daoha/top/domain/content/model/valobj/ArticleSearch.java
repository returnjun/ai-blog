package daoha.top.domain.content.model.valobj;

import daoha.top.types.exception.SiteException;

/** 公开文章检索条件；未指定类型时列表省略独立页面。 */
public record ArticleSearch(String type, Long categoryId, String tag, String keyword) {
    public ArticleSearch {
        type = blankToNull(type);
        tag = blankToNull(tag);
        keyword = blankToNull(keyword);
        if (type != null && !ArticleContent.validType(type)) throw SiteException.invalid("文章类型无效");
        if (categoryId != null && categoryId <= 0) throw SiteException.invalid("分类 ID 无效");
    }
    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }
}
