package daoha.top.domain.letter.service;

import daoha.top.domain.letter.adapter.repository.IFutureLetterRepository;
import daoha.top.domain.letter.model.entity.FutureLetter;
import daoha.top.domain.letter.model.entity.FutureLetter.Draft;
import daoha.top.domain.letter.model.entity.FutureLetter.Header;
import daoha.top.types.exception.SiteException;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class FutureLetterService {
    private final IFutureLetterRepository letters;

    public FutureLetterService(IFutureLetterRepository letters) { this.letters = letters; }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Header schedule(long reader, Draft draft) {
        // 同一读者的并发提交串行化，数据库唯一键再保证一个标识只能创建一封信。
        if (!letters.lockActiveReader(reader)) throw SiteException.conflict("读者账号已停用");
        var existing = letters.byRequest(reader, draft.requestId());
        if (existing.isPresent()) return existing.get().replay(draft);
        draft.checkWindow(letters.now());
        return letters.insert(reader, draft);
    }

    public record Page(List<Header> items, long total) {}
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Page list(long reader, int page, int size) {
        if (page < 1 || size < 1 || size > 50) throw SiteException.invalid("页码须为正整数，每页可显示 1 至 50 封信");
        return new Page(letters.list(reader, (page - 1L) * size, size), letters.count(reader));
    }

    public FutureLetter open(long reader, long id) {
        var letter = letters.find(reader, id).orElseThrow(() -> SiteException.notFound("信件不存在"));
        if (letter.body() == null) throw SiteException.conflict("还没到拆信时间");
        return letter;
    }

    @Transactional
    public void cancel(long reader, long id) {
        if (letters.cancelBeforeDelivery(reader, id)) return;
        if (letters.find(reader, id).isEmpty()) throw SiteException.notFound("信件不存在");
        throw SiteException.conflict("已到投递时间，不能撤销");
    }
}
