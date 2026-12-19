package daoha.top.infrastructure.adapter.repository;

import daoha.top.domain.decision.adapter.repository.IDecisionRepository;
import daoha.top.domain.decision.model.entity.Decision;
import daoha.top.domain.decision.model.entity.DecisionComment;
import daoha.top.domain.decision.model.valobj.DecisionAuthor;
import daoha.top.domain.decision.model.valobj.DecisionDate;
import daoha.top.infrastructure.dao.IDecisionDao;
import daoha.top.infrastructure.dao.po.DecisionPO;
import daoha.top.infrastructure.dao.po.DecisionCommentPO;
import daoha.top.types.model.PageResult;
import org.springframework.stereotype.Repository;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

@Repository
public class DecisionRepository implements IDecisionRepository {
    private final IDecisionDao dao;

    public DecisionRepository(IDecisionDao dao) { this.dao = dao; }

    private IDecisionDao.Filter filter(DecisionAuthor author, LocalDate date) {
        return new IDecisionDao.Filter(author == null ? null : author.readerId(),
                author == null ? null : author.adminId(), date);
    }

    @Override public PageResult<Decision> page(DecisionAuthor onlyAuthor, LocalDate date, long offset, int limit) {
        var filter = filter(onlyAuthor, date);
        var entries = dao.list(filter, offset, limit).stream().map(this::entry).toList();
        return new PageResult<>(entries, dao.count(filter));
    }

    @Override public List<Day> timeline(DecisionAuthor onlyAuthor, LocalDate from, LocalDate through) {
        return dao.timeline(filter(onlyAuthor, null), from, through).stream()
                .map(day -> new Day(day.date(), day.count())).toList();
    }

    @Override public boolean lockActiveAuthor(DecisionAuthor author) {
        return dao.lockActive(author.readerId(), author.adminId()) != null;
    }

    @Override public long recentReaderWrites(long readerId) { return dao.recentWrites(readerId); }

    @Override public Decision add(Decision.Draft draft) {
        var row = new DecisionPO();
        row.setReaderId(draft.author().readerId());
        row.setAdminId(draft.author().adminId());
        row.setDecidedOn(draft.date().value());
        row.setTitle(draft.title());
        row.setDetail(draft.detail());
        dao.insert(row);
        return entry(dao.find(row.getId()));
    }

    @Override public Optional<DecisionAuthor> visibleAuthor(long id, boolean lock) {
        return Optional.ofNullable(dao.visibleAuthor(id, lock)).map(this::author);
    }

    @Override public boolean remove(long id) { return dao.remove(id) == 1; }

    @Override public PageResult<DecisionComment> comments(long id, long offset, int limit) {
        var messages = dao.comments(id, offset, limit).stream().map(this::message).toList();
        return new PageResult<>(messages, dao.commentCount(id));
    }

    @Override public DecisionComment addComment(long id, DecisionAuthor author, String text) {
        var row = new DecisionCommentPO();
        row.setDecisionId(id);
        row.setReaderId(author.readerId());
        row.setAdminId(author.adminId());
        row.setBody(text);
        dao.insertComment(row);
        return message(dao.findComment(row.getId()));
    }

    @Override public Optional<DecisionAuthor> lockCommentAuthor(long id, long commentId) {
        return Optional.ofNullable(dao.lockCommentAuthor(id, commentId)).map(this::author);
    }

    @Override public boolean removeComment(long id, long commentId) { return dao.removeComment(id, commentId) == 1; }

    private DecisionAuthor author(DecisionPO row) {
        return new DecisionAuthor(row.getReaderId(), row.getAdminId(), row.getNickname());
    }

    private DecisionAuthor author(DecisionCommentPO row) {
        return new DecisionAuthor(row.getReaderId(), row.getAdminId(), row.getNickname());
    }

    private Decision entry(DecisionPO row) {
        return new Decision(row.getId(), author(row), new DecisionDate(row.getDecidedOn()), row.getTitle(),
                row.getDetail(), row.getCreatedAt().toInstant(ZoneOffset.UTC), row.getCommentCount(), row.getImageCount());
    }

    private DecisionComment message(DecisionCommentPO row) {
        return new DecisionComment(row.getId(), row.getDecisionId(), author(row), row.getBody(),
                row.getCreatedAt().toInstant(ZoneOffset.UTC));
    }
}
