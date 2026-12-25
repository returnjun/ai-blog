package daoha.top.domain.activity.adapter.repository;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

public interface IStudioActivityRepository {
    record DailyCount(LocalDate date, String code, long count) {}

    void append(long owner, String action, Long resourceId);
    Integer firstYear(long owner);
    List<DailyCount> summarize(long owner, LocalDateTime fromUtc, LocalDateTime untilUtc);
    Map<LocalDate, Long> publicCounts(LocalDateTime fromUtc, LocalDateTime untilUtc);
}
