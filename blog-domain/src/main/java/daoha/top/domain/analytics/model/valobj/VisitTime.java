package daoha.top.domain.analytics.model.valobj;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;

/** 同一次访问共用数据库时间和站点时区，零点按日历计算，兼容夏令时。 */
public record VisitTime(LocalDateTime utcNow, String siteTimezone) {
    public LocalDateTime dayStartUtc() {
        ZoneId zone = ZoneId.of(siteTimezone);
        return utcNow.toInstant(ZoneOffset.UTC).atZone(zone).toLocalDate()
                .atStartOfDay(zone).withZoneSameInstant(ZoneOffset.UTC).toLocalDateTime();
    }
}
