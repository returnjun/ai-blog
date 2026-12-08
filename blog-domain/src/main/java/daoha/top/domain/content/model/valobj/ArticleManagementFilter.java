package daoha.top.domain.content.model.valobj;

import daoha.top.types.exception.SiteException;
import java.util.Objects;

/** 管理员文章列表的联合筛选条件。 */
public record ArticleManagementFilter(Shelf shelf, String type, String visibility, String title) {
    public enum Shelf { ACTIVE, DRAFTS, FINISHED, TRASH }

    public ArticleManagementFilter {
        Objects.requireNonNull(shelf);
        type = optional(type);
        visibility = optional(visibility);
        title = optional(title);
        if (type != null && !ArticleContent.validType(type)) throw SiteException.invalid("文章类型无效");
        if (visibility != null && !"PUBLIC".equals(visibility) && !"PRIVATE".equals(visibility))
            throw SiteException.invalid("文章可见性无效");
        if (title != null && title.codePointCount(0, title.length()) > 200)
            throw SiteException.invalid("标题关键词最多 200 字");
    }

    public static ArticleManagementFilter from(boolean inTrash, String shelf, String type, String visibility, String title) {
        String requestedShelf = optional(shelf);
        Shelf selected = requestedShelf == null ? (inTrash ? Shelf.TRASH : Shelf.ACTIVE) : switch (requestedShelf) {
            case "drafts" -> Shelf.DRAFTS;
            case "finished" -> Shelf.FINISHED;
            case "trash" -> Shelf.TRASH;
            default -> throw SiteException.invalid("文章位置无效");
        };
        if (inTrash && selected != Shelf.TRASH) throw SiteException.invalid("筛选位置与回收站条件冲突");
        return new ArticleManagementFilter(selected, type, visibility, title);
    }

    private static String optional(String input) {
        return input == null || input.isBlank() ? null : input.strip();
    }
}
