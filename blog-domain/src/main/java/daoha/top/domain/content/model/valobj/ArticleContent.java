package daoha.top.domain.content.model.valobj;

import daoha.top.domain.publication.model.valobj.PublicationContent;
import daoha.top.types.exception.SiteException;
import java.time.LocalDate;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** 一次完整保存涉及的内容。首稿允许暂缺标题、正文和访问地址。 */
public record ArticleContent(String slug, String articleType, String title, String summary,
        String bodyMarkdown, Long coverMediaId, List<String> tags,
        String visibility, LocalDate contentDate, Integer featuredRank, Long seriesId) implements PublicationContent {
    private static final Set<String> TYPES = Set.of("TECH", "LIFE", "DIARY", "PAGE");
    public static final String ABOUT_SLUG = "about";

    /** 未指定专栏的普通文章。 */
    public ArticleContent(String slug, String articleType, String title, String summary, String bodyMarkdown,
                          Long coverMediaId, List<String> tags, String visibility, LocalDate contentDate, Integer featuredRank) {
        this(slug, articleType, title, summary, bodyMarkdown, coverMediaId, tags, visibility, contentDate, featuredRank, null);
    }

    public static boolean validType(String type) {
        return type != null && TYPES.contains(type);
    }

    /** 其他独立页面仍保留各自的评论开关。 */
    public static boolean supportsComments(String slug) {
        return !ABOUT_SLUG.equals(slug);
    }

    public ArticleContent withVisibility(String value) {
        return new ArticleContent(slug, articleType, title, summary, bodyMarkdown,
                coverMediaId, tags, value, contentDate, featuredRank, seriesId);
    }

    public ArticleContent withoutSeries() { return withSeries(null); }

    public ArticleContent withSeries(Long id) {
        return new ArticleContent(slug, articleType, title, summary, bodyMarkdown,
                coverMediaId, tags, visibility, contentDate, featuredRank, id);
    }

    /** 关于我是固定导航的独立页面，不能通过普通编辑或定时编辑与其他文章交换身份。 */
    public ArticleContent validatedReplacementOf(ArticleContent previous) {
        var next = validated(false);
        if (ABOUT_SLUG.equals(previous.slug()) != ABOUT_SLUG.equals(next.slug()))
            throw SiteException.invalid("「关于我」的网址标识固定为 about，请通过「关于我」单独创建或修改");
        return next;
    }

    /** 去除标签首尾空白、空项和重复项，保留首次出现顺序。 */
    public ArticleContent validated(boolean creating) {
        String address = creating && (slug == null || slug.isBlank()) ? "draft-" + UUID.randomUUID() : slug;
        String type = creating && articleType == null ? "TECH" : articleType;
        String scope = creating && visibility == null ? "PRIVATE" : visibility;
        if (!ContentSlug.isValid(address, 160)) throw SiteException.invalid("文章地址格式不正确");
        if (!validType(type)) throw SiteException.invalid("文章类型无效");
        if (ABOUT_SLUG.equals(address) && !"PAGE".equals(type))
            throw SiteException.invalid("网址标识 about 仅供「关于我」独立页面使用");
        if (!"PUBLIC".equals(scope) && !"PRIVATE".equals(scope)) throw SiteException.invalid("文章可见性无效");
        if (length(title) > 200 || length(summary) > 500) throw SiteException.invalid("标题最多 200 字，摘要最多 500 字");
        if (contentDate != null && (contentDate.getYear() < 1000 || contentDate.getYear() > 9999))
            throw SiteException.invalid("记录日期的年份须在 1000 到 9999 之间");
        if (coverMediaId != null && coverMediaId <= 0)
            throw SiteException.invalid("封面 ID 无效");
        if (seriesId != null && seriesId <= 0) throw SiteException.invalid("专栏编号无效");
        if (seriesId != null && "PAGE".equals(type)) throw SiteException.invalid("独立页面不能加入专栏");
        if (featuredRank != null && featuredRank < 0) throw SiteException.invalid("精选排名须大于等于零");
        var normalized = new LinkedHashSet<String>();
        if (tags != null) {
            for (String tag : tags) {
                if (tag != null && !tag.isBlank()) normalized.add(tag.strip());
            }
        }
        return new ArticleContent(address, type, title == null ? "" : title, summary,
                bodyMarkdown == null ? "" : bodyMarkdown, coverMediaId,
                List.copyOf(normalized), scope, contentDate, featuredRank, seriesId);
    }

    private static int length(String value) {
        return value == null ? 0 : value.codePointCount(0, value.length());
    }

    @Override public Long mediaId() { return coverMediaId; }
    @Override public String markdown() { return bodyMarkdown; }
    @Override public boolean publicWhenPublished() { return "PUBLIC".equals(visibility); }

    @Override public void requirePublishable() {
        if (title == null || title.isBlank()) throw SiteException.invalid("发布文章前请填写标题");
    }
}
