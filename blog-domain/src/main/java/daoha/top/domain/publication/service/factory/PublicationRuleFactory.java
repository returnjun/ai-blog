package daoha.top.domain.publication.service.factory;

import daoha.top.domain.media.service.MediaReferenceService;
import daoha.top.domain.media.service.MediaReferenceService.Disclosure;
import daoha.top.domain.publication.model.valobj.PublicationAction;
import daoha.top.domain.publication.model.valobj.PublicationContent;
import daoha.top.domain.publication.service.rule.PublicationRule;
import daoha.top.types.exception.SiteException;
import org.springframework.stereotype.Component;

import java.util.List;

/** 按本次写入的目标状态装配规则。请求数据只属于本次规则链，工厂可并发复用。 */
@Component
public class PublicationRuleFactory {
    private final MediaReferenceService media;

    public PublicationRuleFactory(MediaReferenceService media) {
        this.media = media;
    }

    /** 已发布内容先检查必填项，所有写入都按统一顺序锁定并检查媒体。 */
    public PublicationRule forWrite(long owner, PublicationContent content, boolean published) {
        return forWrite(owner, content, published, List.of());
    }

    public PublicationRule forWrite(long owner, PublicationContent content, boolean published,
                                    List<Long> publicMedia) {
        return forWrite(owner, content, published, publicMedia, Disclosure.IMMEDIATE);
    }

    public PublicationRule forWrite(long owner, PublicationContent content, boolean published,
                                    List<Long> publicMedia, Disclosure disclosure) {
        PublicationRule references = () -> media.check(owner, content.mediaId(), content.markdown(),
                published && content.publicWhenPublished(), publicMedia, disclosure);
        return published ? PublicationRule.inOrder(content::requirePublishable, references) : references;
    }

    /** 恢复时沿用入回收站前的发布状态。下线或回收须能在引用文件失效时继续执行。 */
    public PublicationRule forTransition(long owner, PublicationContent content, String status, boolean inTrash,
                                         PublicationAction action, String conflictMessage) {
        return forTransition(owner, content, status, inTrash, action, conflictMessage, List.of());
    }

    public PublicationRule forTransition(long owner, PublicationContent content, String status, boolean inTrash,
                                         PublicationAction action, String conflictMessage, List<Long> publicMedia) {
        PublicationRule allowed = () -> {
            if (!action.allows(status, inTrash)) throw SiteException.conflict(conflictMessage);
        };
        return switch (action) {
            case PUBLISH -> PublicationRule.inOrder(allowed, forWrite(owner, content, true, publicMedia));
            case RESTORE -> PublicationRule.inOrder(allowed, forWrite(owner, content, "PUBLISHED".equals(status)));
            case OFFLINE, TRASH -> allowed;
        };
    }
}
