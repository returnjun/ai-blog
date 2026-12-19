package daoha.top.domain.activity.model.valobj;

import java.time.LocalDate;
import java.util.List;

public record ActivityCalendar(LocalDate startDate, LocalDate endDate, LocalDate today, int firstYear,
                               long total, List<Day> days) {
    public record Day(LocalDate date, long count, List<Action> actions) {}
    public record Action(String code, String label, long count) {}
}
