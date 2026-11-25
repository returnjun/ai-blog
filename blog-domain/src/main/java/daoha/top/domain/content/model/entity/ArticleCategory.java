package daoha.top.domain.content.model.entity;

import daoha.top.domain.content.model.valobj.ContentSlug;
import daoha.top.types.exception.SiteException;

/** 可被多篇文章共享的一级主题分类。 */
public record ArticleCategory(Long id, String name, String slug, int sortOrder) {
    public ArticleCategory {
        if (name == null || name.isBlank()) throw SiteException.invalid("请填写分类名称");
        name = name.strip();
        if (name.codePointCount(0, name.length()) > 100) throw SiteException.invalid("分类名称最多 100 字");
        if (!ContentSlug.isValid(slug, 100)) throw SiteException.invalid("分类地址格式不正确");
        if (sortOrder < 0) throw SiteException.invalid("排序不能为负数");
    }
}
