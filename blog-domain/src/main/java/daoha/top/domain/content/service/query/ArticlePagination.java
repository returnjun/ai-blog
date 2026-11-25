package daoha.top.domain.content.service.query;

import daoha.top.types.exception.SiteException;

/** 从 1 开始的文章页码，每页最多 100 篇。 */
public final class ArticlePagination {
    private ArticlePagination() {}
    public static long offset(int page, int size) {
        if (page < 1 || size < 1 || size > 100) throw SiteException.invalid("页码须为正数，每页 1 至 100 篇");
        return (long) (page - 1) * size;
    }
}
