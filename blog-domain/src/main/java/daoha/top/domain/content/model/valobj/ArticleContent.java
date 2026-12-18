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
        String bodyMarkdown, Long categoryId, Long coverMediaId, List<String> tags,
        String visibility, LocalDate contentDate, Integer featuredRank) implements PublicationContent {
    private static final Set<String> TYPES = Set.of("TECH", "LIFE", "DIARY", "PAGE");

    public static boolean validType(String type) {
        return type != null && TYPES.contains(type);
    }

    public ArticleContent withVisibility(String value) {
        return new ArticleContent(slug, articleType, title, summary, bodyMarkdown, categoryId,
                coverMediaId, tags, value, contentDate, featuredRank);
    }

    /** 去除标签首尾空白、空项和重复项，保留首次出现顺序。 */
    public ArticleContent validated(boolean creating) {
        String address = creating && (slug == null || slug.isBlank()) ? "draft-" + UUID.randomUUID() : slug;
        String type = creating && articleType == null ? "TECH" : articleType;
        String scope = creating && visibility == null ? "PRIVATE" : visibility;
        if (!ContentSlug.isValid(address, 160)) throw SiteException.invalid("文章地址格式不正确");
        if (!validType(type)) throw SiteException.invalid("文章类型无效");
        if (!"PUBLIC".equals(scope) && !"PRIVATE".equals(scope)) throw SiteException.invalid("文章可见性无效");
        if (length(title) > 200 || length(summary) > 500) throw SiteException.invalid("标题最多 200 字，摘要最多 500 字");
        if ((categoryId != null && categoryId <= 0) || (coverMediaId != null && coverMediaId <= 0))
            throw SiteException.invalid("分类或封面 ID 无效");
        if (featuredRank != null && featuredRank < 0) throw SiteException.invalid("精选排名须大于等于零");
        var normalized = new LinkedHashSet<String>();
        if (tags != null) {
            for (String tag : tags) {
                if (tag != null && !tag.isBlank()) normalized.add(tag.strip());
            }
        }
        return new ArticleContent(address, type, title == null ? "" : title, summary,
                bodyMarkdown == null ? "" : bodyMarkdown, categoryId, coverMediaId,
                List.copyOf(normalized), scope, contentDate, featuredRank);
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
