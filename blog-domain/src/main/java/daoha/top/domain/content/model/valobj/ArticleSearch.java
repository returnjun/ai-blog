package daoha.top.domain.content.model.valobj;

import daoha.top.domain.content.model.entity.ArticleSeries;
import daoha.top.types.exception.SiteException;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;

/** 公开文章检索条件；未指定类型时列表省略独立页面。 */
public record ArticleSearch(String type, String tag, String keyword, LocalDate publishedDate, Long seriesId) {
    public ArticleSearch {
        type = blankToNull(type);
        tag = blankToNull(tag);
        keyword = blankToNull(keyword);
        if (type != null && !ArticleContent.validType(type)) throw SiteException.invalid("文章类型无效");
        if (publishedDate != null && (publishedDate.getYear() < 1000 || publishedDate.getYear() > 9999))
            throw SiteException.invalid("发布日期超出支持范围");
    }

    /** 只有省略参数才表示不限日期，空值和无效日期不能退化为查询全部文章。 */
    public static ArticleSearch parse(String type, String tag, String keyword, String publishedDate, String seriesId) {
        try {
            LocalDate date = publishedDate == null ? null : LocalDate.parse(publishedDate);
            if (date != null && !date.toString().equals(publishedDate))
                throw SiteException.invalid("发布日期格式应为 YYYY-MM-DD");
            return new ArticleSearch(type, tag, keyword, date, ArticleSeries.parseId(seriesId));
        } catch (DateTimeParseException invalid) {
            throw SiteException.invalid("请填写有效的发布日期，格式为 YYYY-MM-DD");
        }
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }
}
