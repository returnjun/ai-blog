package daoha.top.domain.decision.model.valobj;

import daoha.top.types.exception.SiteException;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;

/** 日历日期独立于发帖时间，不经过 UTC 时间戳换算。 */
public record DecisionDate(LocalDate value) {
    public DecisionDate {
        if (value == null || value.getYear() < 1000 || value.getYear() > 9999)
            throw SiteException.invalid("请选择有效的决定日期");
    }

    public static DecisionDate parse(String raw) {
        try {
            return new DecisionDate(raw == null ? null : LocalDate.parse(raw));
        } catch (DateTimeParseException invalid) {
            throw SiteException.invalid("日期格式应为年-月-日，请选择有效日期");
        }
    }
}
