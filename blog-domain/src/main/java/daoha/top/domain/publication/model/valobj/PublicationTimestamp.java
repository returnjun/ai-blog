package daoha.top.domain.publication.model.valobj;

import daoha.top.types.exception.SiteException;
import java.time.DateTimeException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;

/** 文章、作品和工具统一接收带偏移的时间点，并按 MySQL DATETIME(6) 的 UTC 精度保存。 */
public final class PublicationTimestamp {
    private static final Instant MIN = Instant.parse("1000-01-01T00:00:00Z");

    private PublicationTimestamp() {}

    public static Instant parse(String text) {
        try {
            return OffsetDateTime.parse(text).toInstant();
        } catch (DateTimeException invalid) {
            throw SiteException.invalid("请提供带时区的有效发布时间");
        }
    }

    public static Instant pastOrPresent(Instant value, String futureMessage) {
        if (value.isBefore(MIN)) throw SiteException.invalid("发布时间超出可保存的日期范围");
        if (value.isAfter(Instant.now())) throw SiteException.invalid(futureMessage);
        return value.truncatedTo(ChronoUnit.MICROS);
    }
}
