package daoha.top.domain.decision.model.entity;

import daoha.top.domain.decision.model.valobj.DecisionAuthor;
import daoha.top.domain.decision.model.valobj.DecisionDate;
import daoha.top.domain.decision.model.valobj.DecisionText;
import java.time.Instant;

/** 决定是留言的可见性边界，留言独立分页，不把整个讨论串载入内存。 */
public record Decision(long id, DecisionAuthor author, DecisionDate date, String title, String detail,
                       Instant createdAt, long commentCount, int imageCount) {
    public record Draft(DecisionAuthor author, DecisionDate date, String title, String detail) {
        public Draft {
            title = DecisionText.title(title);
            detail = DecisionText.detail(detail);
        }
    }
}
