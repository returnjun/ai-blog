package daoha.top.infrastructure.adapter.repository;

import daoha.top.domain.activity.adapter.repository.IStudioActivityRepository;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.HashMap;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class StudioActivityRepository implements IStudioActivityRepository {
    private final JdbcTemplate jdbc;

    public StudioActivityRepository(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    @Override public Map<LocalDate, Long> publicCounts(LocalDateTime fromUtc, LocalDateTime untilUtc) {
        return jdbc.query("""
                SELECT DATE(DATE_ADD(a.occurred_at, INTERVAL 8 HOUR)) AS local_day, COUNT(*) AS amount
                FROM studio_activity a JOIN admin_user u ON u.id=a.owner_id AND u.status='ENABLED'
                WHERE a.occurred_at>=? AND a.occurred_at<? AND a.occurred_at<=UTC_TIMESTAMP(6)
                GROUP BY local_day
                """, rs -> {
            Map<LocalDate, Long> counts = new HashMap<>();
            while (rs.next()) counts.put(rs.getObject(1, LocalDate.class), rs.getLong(2));
            return counts;
        }, fromUtc, untilUtc);
    }

    @Override public void append(long owner, String action, Long resourceId) {
        jdbc.update("INSERT INTO studio_activity(owner_id, action, resource_id) VALUES (?,?,?)",
                owner, action, resourceId);
    }

    @Override public Integer firstYear(long owner) {
        return jdbc.queryForObject("SELECT YEAR(DATE_ADD(MIN(occurred_at), INTERVAL 8 HOUR)) " +
                "FROM studio_activity WHERE owner_id=?", Integer.class, owner);
    }

    @Override public List<DailyCount> summarize(long owner, LocalDateTime fromUtc, LocalDateTime untilUtc) {
        return jdbc.query("""
                SELECT DATE(DATE_ADD(occurred_at, INTERVAL 8 HOUR)) AS local_day, action, COUNT(*) AS amount
                FROM studio_activity
                WHERE owner_id=? AND occurred_at>=? AND occurred_at<?
                GROUP BY local_day, action
                ORDER BY local_day, amount DESC, action
                """, (rs,n) -> new DailyCount(rs.getObject(1, LocalDate.class), rs.getString(2), rs.getLong(3)),
                owner, fromUtc, untilUtc);
    }
}
