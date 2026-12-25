package daoha.top.api.dto;

import java.time.LocalDate;
import java.util.List;

public record StudioActivityDTO(LocalDate startDate, LocalDate endDate, LocalDate today, int firstYear,
                                long total, int activeDays, List<Day> days) {
    public record Day(LocalDate date, long count, List<Action> actions) {}
    public record Action(String code, String label, long count) {}
    public record PublicMonth(LocalDate startDate, LocalDate endDate, long total, long activeDays, List<Count> days) {}
    public record Count(LocalDate date, long count) {}
}
