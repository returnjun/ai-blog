package daoha.top.domain.content.model.valobj;

import daoha.top.types.exception.SiteException;

/** 空文本表示跟随文章内容。版本只属于本篇文章的搜索展示设置。 */
public record ArticleSeo(String title, String description, String coverAlt, boolean noIndex, long version) {
    public ArticleSeo {
        title = clean(title, 120, "搜索标题");
        description = clean(description, 300, "搜索描述");
        coverAlt = clean(coverAlt, 160, "封面替代文字");
        if (version < 0) throw SiteException.invalid("请提供有效的 SEO 版本");
    }

    public boolean automatic() {
        return !noIndex && title.isEmpty() && description.isEmpty() && coverAlt.isEmpty();
    }

    private static String clean(String value, int limit, String label) {
        String text = value == null ? "" : value.strip();
        if (text.codePointCount(0, text.length()) > limit || text.indexOf(0) >= 0)
            throw SiteException.invalid(label + "无效，最多 " + limit + " 个字符");
        return text;
    }
}
