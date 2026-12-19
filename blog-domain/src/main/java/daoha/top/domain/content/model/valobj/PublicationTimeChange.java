package daoha.top.domain.content.model.valobj;

import daoha.top.types.exception.SiteException;
import java.time.DateTimeException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;

/** 省略字段保留原值，空串只用于取消草稿预设。 */
public record PublicationTimeChange(boolean supplied, Instant value) {
    public static final PublicationTimeChange KEEP = new PublicationTimeChange(false, null);
    private static final Instant MIN = Instant.parse("1000-01-01T00:00:00Z");

    public static PublicationTimeChange parse(String text) {
        if (text == null) return KEEP;
        if (text.isEmpty()) return new PublicationTimeChange(true, null);
        try {
            return new PublicationTimeChange(true, OffsetDateTime.parse(text).toInstant());
        } catch (DateTimeException invalid) {
            throw SiteException.invalid("请提供带时区的有效发布时间");
        }
    }

    public Instant resolve(Instant current, boolean draft) {
        if (!supplied) return current;
        if (value == null) {
            if (!draft) throw SiteException.invalid("已发表文章的发布时间不能为空");
            return null;
        }
        if (value.isBefore(MIN)) throw SiteException.invalid("发布时间超出可保存的日期范围");
        if (value.isAfter(Instant.now())) throw SiteException.invalid("请选择「定时发布」来预约未来时间");
        return value.truncatedTo(ChronoUnit.MICROS);
    }

    public Instant scheduledTime() {
        if (value == null || value.isAfter(Instant.parse("9999-12-31T15:59:59.999999Z")))
            throw SiteException.invalid("请提供有效的定时发布时间");
        Instant at = value.truncatedTo(ChronoUnit.MICROS);
        if (!at.isAfter(Instant.now())) throw SiteException.invalid("预约时间已过，请选择未来的时间");
        return at;
    }
}
