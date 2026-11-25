package daoha.top.domain.content.model.entity;

import daoha.top.domain.content.model.valobj.ArticleAction;
import daoha.top.domain.content.model.valobj.ArticleContent;
import daoha.top.types.exception.SiteException;
import java.time.Instant;

/** 管理员的文章快照；状态和版本与写入内容分别维护。 */
public record ManagedArticle(long id, ArticleContent content, String status, int version,
                            Instant createdAt, Instant updatedAt, Instant publishedAt, Instant deletedAt) {
    public void requireVersion(Integer expected) {
        if (expected == null || expected < 0) throw SiteException.invalid("请提供当前文章版本");
        if (version != expected) throw SiteException.conflict("文章已被修改，请重新加载后保存");
    }

    public void requireEditable(boolean autosave) {
        if (deletedAt != null) throw SiteException.conflict("请先从回收站恢复文章");
        if (autosave && !"DRAFT".equals(status)) throw SiteException.conflict("只允许自动保存草稿");
    }

    public void requireAction(ArticleAction action) {
        boolean allowed = switch (action) {
            case RESTORE -> deletedAt != null;
            case TRASH -> deletedAt == null;
            case OFFLINE -> deletedAt == null && "PUBLISHED".equals(status);
            case PUBLISH -> deletedAt == null && ("DRAFT".equals(status) || "OFFLINE".equals(status));
        };
        if (!allowed) throw SiteException.conflict("文章当前状态不支持此操作");
        if (action == ArticleAction.PUBLISH) content.requirePublishable();
    }

    public boolean published() {
        return "PUBLISHED".equals(status);
    }
}
