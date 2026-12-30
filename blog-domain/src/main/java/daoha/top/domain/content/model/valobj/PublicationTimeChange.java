package daoha.top.domain.content.model.valobj;

import daoha.top.domain.publication.model.valobj.PublicationTimestamp;
import daoha.top.types.exception.SiteException;
import java.time.Instant;
import java.time.temporal.ChronoUnit;

/** 省略字段保留原值，空串只用于取消草稿预设。 */
public record PublicationTimeChange(boolean supplied, Instant value) {
    public static final PublicationTimeChange KEEP = new PublicationTimeChange(false, null);

    public static PublicationTimeChange parse(String text) {
        if (text == null) return KEEP;
        if (text.isEmpty()) return new PublicationTimeChange(true, null);
        return new PublicationTimeChange(true, PublicationTimestamp.parse(text));
    }

    public Instant resolve(Instant current, boolean draft) {
        if (!supplied) return current;
        if (value == null) {
            if (!draft) throw SiteException.invalid("已发表文章的发布时间不能为空");
            return null;
        }
        return PublicationTimestamp.pastOrPresent(value, "请选择「定时发布」来预约未来时间");
    }

    public Instant scheduledTime() {
        if (value == null || value.isAfter(Instant.parse("9999-12-31T15:59:59.999999Z")))
            throw SiteException.invalid("请提供有效的定时发布时间");
        Instant at = value.truncatedTo(ChronoUnit.MICROS);
        if (!at.isAfter(Instant.now())) throw SiteException.invalid("预约时间已过，请选择未来的时间");
        return at;
    }
}
