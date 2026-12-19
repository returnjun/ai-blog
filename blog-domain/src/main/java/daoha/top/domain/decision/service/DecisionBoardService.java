package daoha.top.domain.decision.service;

import daoha.top.domain.decision.adapter.repository.IDecisionRepository;
import daoha.top.domain.decision.adapter.port.IDecisionPhotoStore;
import daoha.top.domain.decision.model.valobj.DecisionPhotos;
import daoha.top.domain.decision.model.entity.Decision;
import daoha.top.domain.decision.model.entity.DecisionComment;
import daoha.top.domain.decision.model.valobj.DecisionAuthor;
import daoha.top.domain.decision.model.valobj.DecisionDate;
import daoha.top.domain.decision.model.valobj.DecisionText;
import daoha.top.types.exception.SiteException;
import daoha.top.types.model.PageResult;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;

@Service
public class DecisionBoardService {
    public record Board(PageResult<Decision> entries, List<IDecisionRepository.Day> days) {}
    public static final class RateExceeded extends RuntimeException {
        public RateExceeded() { super("每分钟最多发布 5 次决定或留言，请稍后再试"); }
    }

    private final IDecisionRepository decisions;
    private final IDecisionPhotoStore photos;

    public DecisionBoardService(IDecisionRepository decisions, IDecisionPhotoStore photos) {
        this.decisions = decisions;
        this.photos = photos;
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Board board(DecisionAuthor onlyAuthor, String date, String from, int page, int size) {
        LocalDate selected = date == null ? null : DecisionDate.parse(date).value();
        LocalDate first = from != null ? DecisionDate.parse(from).value()
                : selected != null ? selected : LocalDate.now(ZoneOffset.UTC).minusDays(6);
        LocalDate last = first.plusDays(6);
        if (last.getYear() > 9999) last = LocalDate.of(9999, 12, 31);
        // 日期筛选只影响下方列表，时间轴持续展示同一视角下相邻日期的决定数量。
        return new Board(decisions.page(onlyAuthor, selected, offset(page, size), size),
                decisions.timeline(onlyAuthor, first, last));
    }

    @Transactional
    public Decision publish(DecisionAuthor author, String date, String title, String detail, DecisionPhotos images) {
        var draft = new Decision.Draft(author, DecisionDate.parse(date), title, detail);
        checkPosting(author);
        Decision row = decisions.add(draft);
        if (images.files().isEmpty()) return row;
        photos.save(row.id(), images);
        return new Decision(row.id(), row.author(), row.date(), row.title(), row.detail(), row.createdAt(),
                row.commentCount(), images.files().size());
    }

    public IDecisionPhotoStore.Photo photo(long decisionId, int position) {
        return photos.open(decisionId, position);
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public PageResult<DecisionComment> comments(long id, int page, int size) {
        visible(id, false);
        return decisions.comments(id, offset(page, size), size);
    }

    @Transactional
    public DecisionComment comment(DecisionAuthor author, long id, String body) {
        String text = DecisionText.comment(body);
        checkPosting(author);
        visible(id, true);
        return decisions.addComment(id, author, text);
    }

    @Transactional
    public void withdraw(DecisionAuthor actor, long id) {
        if (!actor.mayRemove(visible(id, true)) || !decisions.remove(id))
            throw SiteException.notFound("决定不存在或已撤回");
    }

    @Transactional
    public void withdrawComment(DecisionAuthor actor, long id, long commentId) {
        visible(id, true);
        var author = decisions.lockCommentAuthor(id, commentId);
        if (author.isEmpty() || !actor.mayRemove(author.get()) || !decisions.removeComment(id, commentId))
            throw SiteException.notFound("留言不存在或已撤回");
    }

    // 留言写入与撤回决定都先锁定决定行。撤回后的直链也不能访问或新增留言。
    private DecisionAuthor visible(long id, boolean lock) {
        return decisions.visibleAuthor(id, lock).orElseThrow(() -> SiteException.notFound("决定不存在或已撤回"));
    }

    private void checkPosting(DecisionAuthor author) {
        if (!decisions.lockActiveAuthor(author)) throw SiteException.conflict("账号已停用");
        if (!author.isOwner() && decisions.recentReaderWrites(author.readerId()) >= 5) throw new RateExceeded();
    }

    private long offset(int page, int size) {
        if (page < 1 || size < 1 || size > 100) throw SiteException.invalid("页码须为正数，每页可选 1 至 100 条");
        return (long) (page - 1) * size;
    }
}
