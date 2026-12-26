package daoha.top.domain.letter.model.entity;

import daoha.top.types.exception.SiteException;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

public record FutureLetter(Header header, String body) {
    public enum Status { PENDING, SENDING, SENT, FAILED, CANCELLED }
    public record Header(long id, String subject, Instant deliverAt, Instant createdAt, Status status, Instant sentAt) {}

    public record Draft(UUID requestId, String subject, String body, Instant deliverAt) {
        public Draft {
            if (requestId == null || deliverAt == null) throw SiteException.invalid("请填写请求标识和投递时间");
            subject = text(subject, 80, "标题");
            if (subject.codePoints().anyMatch(Character::isISOControl)
                    || subject.contains("\u2028") || subject.contains("\u2029"))
                throw SiteException.invalid("标题不能包含换行或控制字符");
            body = text(body, 5000, "正文");
            deliverAt = deliverAt.truncatedTo(ChronoUnit.MICROS);
        }

        // 只对第一次写入校验时间。原请求超时后重试时可能已接近甚至超过投递时间。
        public void checkWindow(Instant now) {
            if (deliverAt.isBefore(now.plusSeconds(60))
                    || deliverAt.isAfter(now.atOffset(ZoneOffset.UTC).plusYears(10).toInstant()))
                throw SiteException.invalid("请选择 1 分钟后至 10 年内的投递时间");
        }

        private static String text(String raw, int limit, String name) {
            if (raw == null || raw.isBlank() || raw.indexOf(0) >= 0 || raw.codePointCount(0, raw.length()) > limit)
                throw SiteException.invalid(name + "需要 1 到 " + limit + " 个字");
            return raw;
        }
    }

    public Header replay(Draft draft) {
        if (header.status() == Status.CANCELLED) throw SiteException.conflict("这封信已撤销，请使用新的请求标识");
        if (!header.subject().equals(draft.subject()) || !body.equals(draft.body()) || !header.deliverAt().equals(draft.deliverAt()))
            throw SiteException.conflict("此请求标识已用于其他信件");
        return header;
    }
}
