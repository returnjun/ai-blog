package daoha.top.domain.activity.model.valobj;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/** 公开视图只有本站最近三十个自然日的计数。 */
public record PublicActivity(LocalDate startDate, LocalDate endDate, long total, long activeDays, List<Day> days) {
    public record Day(LocalDate date, long count) {}

    public static PublicActivity monthEnding(LocalDate today, Map<LocalDate, Long> counts) {
        LocalDate start = today.minusDays(29);
        List<Day> days = start.datesUntil(today.plusDays(1))
                .map(day -> new Day(day, counts.getOrDefault(day, 0L))).toList();
        return new PublicActivity(start, today, days.stream().mapToLong(Day::count).sum(),
                days.stream().filter(d -> d.count() > 0).count(), days);
    }
}
