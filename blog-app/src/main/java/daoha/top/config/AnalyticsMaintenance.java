package daoha.top.config;

import daoha.top.domain.analytics.service.AnalyticsService;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

/** 每分钟分批回收过期标识；在线人数始终由时间条件直接判定。 */
@Configuration
@EnableScheduling
public class AnalyticsMaintenance {
    private final AnalyticsService analytics;

    public AnalyticsMaintenance(AnalyticsService analytics) { this.analytics = analytics; }

    @Scheduled(initialDelay = 60_000, fixedDelay = 60_000)
    public void cleanup() {
        for (int batch = 0; batch < 10; batch++) {
            if (!analytics.purgeExpired()) return;
        }
    }
}
