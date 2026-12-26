package daoha.top.infrastructure.adapter.repository;

import daoha.top.domain.letter.adapter.repository.IFutureLetterRepository;
import daoha.top.domain.letter.model.entity.FutureLetter;
import daoha.top.domain.letter.model.entity.FutureLetter.Draft;
import daoha.top.domain.letter.model.entity.FutureLetter.Header;
import daoha.top.domain.letter.model.entity.FutureLetter.Status;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
public class FutureLetterRepository implements IFutureLetterRepository {
    private static final String HEADER = "SELECT id, subject, deliver_at, created_at, status, sent_at ";
    private static final String VISIBLE = " FROM future_letter WHERE reader_id=? AND status<>'CANCELLED' ";
    private final JdbcTemplate db;

    public FutureLetterRepository(JdbcTemplate db) { this.db = db; }

    @Override public boolean lockActiveReader(long reader) {
        return !db.queryForList("SELECT id FROM reader_account WHERE id=? AND status='ACTIVE' FOR UPDATE",
                Long.class, reader).isEmpty();
    }

    @Override public Instant now() {
        return db.queryForObject("SELECT UTC_TIMESTAMP(6)", LocalDateTime.class).toInstant(ZoneOffset.UTC);
    }

    @Override public Optional<FutureLetter> byRequest(long reader, UUID requestId) {
        return db.query(HEADER + ", body FROM future_letter WHERE reader_id=? AND request_id=?",
                this::letter, reader, requestId.toString()).stream().findFirst();
    }

    @Override public Header insert(long reader, Draft draft) {
        var time = LocalDateTime.ofInstant(draft.deliverAt(), ZoneOffset.UTC);
        String key = draft.requestId().toString();
        db.update("""
                INSERT INTO future_letter(reader_id, request_id, subject, body, deliver_at, available_at)
                VALUES(?,?,?,?,?,?)
                """, reader, key, draft.subject(), draft.body(), time, time);
        return db.queryForObject(HEADER + "FROM future_letter WHERE reader_id=? AND request_id=?", this::header, reader, key);
    }

    @Override public List<Header> list(long reader, long offset, int size) {
        return db.query(HEADER + VISIBLE + "ORDER BY created_at DESC, id DESC LIMIT ? OFFSET ?",
                this::header, reader, size, offset);
    }

    @Override public long count(long reader) {
        return db.queryForObject("SELECT COUNT(*)" + VISIBLE, Long.class, reader);
    }

    @Override public Optional<FutureLetter> find(long reader, long id) {
        // 查看的截止时间与撤销、调度共用数据库时钟。到期前正文不会离开数据库。
        return db.query(HEADER + ", IF(deliver_at<=UTC_TIMESTAMP(6),body,NULL) AS body" + VISIBLE + "AND id=?",
                this::letter, reader, id).stream().findFirst();
    }

    @Override public boolean cancelBeforeDelivery(long reader, long id) {
        return db.update("""
                UPDATE future_letter SET status='CANCELLED', subject='', body='', available_at=NULL
                WHERE id=? AND reader_id=? AND status='PENDING' AND deliver_at>UTC_TIMESTAMP(6)
                """, id, reader) == 1;
    }

    @Override @Transactional
    public Optional<Dispatch> claimNext() {
        var next = db.query("""
                SELECT id, reader_id, attempts, subject, body FROM future_letter
                WHERE available_at <= UTC_TIMESTAMP(6) AND deliver_at <= UTC_TIMESTAMP(6)
                  AND status IN ('PENDING','SENDING')
                ORDER BY available_at, id LIMIT 1 FOR UPDATE SKIP LOCKED
                """, (rs, i) -> new Candidate(rs.getLong("id"), rs.getLong("reader_id"), rs.getInt("attempts"),
                rs.getString("subject"), rs.getString("body"))).stream().findFirst();
        if (next.isEmpty()) return Optional.empty();
        var c = next.get();
        // 发送时重新核实账户，收件地址来自账户表，客户端不能指定。
        String email = db.queryForList("SELECT email FROM reader_account WHERE id=? AND status='ACTIVE'",
                String.class, c.reader()).stream().findFirst().orElse(null);
        db.update("""
                UPDATE future_letter SET status='SENDING', attempts=attempts+1,
                    available_at=UTC_TIMESTAMP(6)+INTERVAL 5 MINUTE WHERE id=?
                """, c.id());
        return Optional.of(new Dispatch(c.id(), c.attempts() + 1, email, c.subject(), c.body()));
    }

    @Override public boolean finish(Dispatch task, boolean sent, int retryInSeconds) {
        // attempts 是这次领取的版本。租约过期后，旧工作线程无法覆盖新结果。
        return db.update("""
                UPDATE future_letter SET status=?, sent_at=IF(?,UTC_TIMESTAMP(6),NULL),
                  available_at=IF(? > 0,TIMESTAMPADD(SECOND,?,UTC_TIMESTAMP(6)),NULL)
                WHERE id=? AND status='SENDING' AND attempts=?
                """, sent ? "SENT" : retryInSeconds > 0 ? "PENDING" : "FAILED",
                sent, retryInSeconds, retryInSeconds, task.id(), task.attempt()) == 1;
    }

    private record Candidate(long id, long reader, int attempts, String subject, String body) {}
    private FutureLetter letter(ResultSet row, int index) throws SQLException {
        return new FutureLetter(header(row, index), row.getString("body"));
    }
    private Header header(ResultSet row, int index) throws SQLException {
        return new Header(row.getLong("id"), row.getString("subject"), instant(row, "deliver_at"),
                instant(row, "created_at"), Status.valueOf(row.getString("status")), instant(row, "sent_at"));
    }
    private Instant instant(ResultSet row, String column) throws SQLException {
        var value = row.getObject(column, LocalDateTime.class);
        return value == null ? null : value.toInstant(ZoneOffset.UTC);
    }
}
