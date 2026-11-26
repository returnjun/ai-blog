package daoha.top.domain.publication.service.rule;

import java.util.List;

/** 一项发布前置校验。在调用方的写事务中依次执行，任一规则拒绝即停止。 */
@FunctionalInterface
public interface PublicationRule {
    void check();

    static PublicationRule inOrder(PublicationRule... rules) {
        List<PublicationRule> ordered = List.of(rules);
        return () -> ordered.forEach(PublicationRule::check);
    }
}
