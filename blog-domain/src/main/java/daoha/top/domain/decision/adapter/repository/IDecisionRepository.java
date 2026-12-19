package daoha.top.domain.decision.adapter.repository;

import daoha.top.domain.decision.model.entity.Decision;
import daoha.top.domain.decision.model.entity.DecisionComment;
import daoha.top.domain.decision.model.valobj.DecisionAuthor;
import daoha.top.types.model.PageResult;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface IDecisionRepository {
    record Day(LocalDate date, long count) {}
    PageResult<Decision> page(DecisionAuthor onlyAuthor, LocalDate date, long offset, int limit);
    List<Day> timeline(DecisionAuthor onlyAuthor, LocalDate from, LocalDate through);
    boolean lockActiveAuthor(DecisionAuthor author);
    long recentReaderWrites(long readerId);
    Decision add(Decision.Draft draft);
    Optional<DecisionAuthor> visibleAuthor(long decisionId, boolean lock);
    boolean remove(long decisionId);
    PageResult<DecisionComment> comments(long decisionId, long offset, int limit);
    DecisionComment addComment(long decisionId, DecisionAuthor author, String text);
    Optional<DecisionAuthor> lockCommentAuthor(long decisionId, long commentId);
    boolean removeComment(long decisionId, long commentId);
}
