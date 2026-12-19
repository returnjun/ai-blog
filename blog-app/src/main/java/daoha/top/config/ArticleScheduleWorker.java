package daoha.top.config;

import daoha.top.domain.content.service.ArticleScheduleService;
import daoha.top.types.exception.SiteException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** 每篇文章使用独立事务。重启后直接扫描数据库里仍未执行的到期计划。 */
@Component
public class ArticleScheduleWorker {
    private static final Logger LOG = LoggerFactory.getLogger(ArticleScheduleWorker.class);
    private final ArticleScheduleService schedules;

    public ArticleScheduleWorker(ArticleScheduleService schedules) {
        this.schedules = schedules;
    }

    @Scheduled(fixedDelayString = "${personal-site.articles.schedule-poll-ms:1000}")
    public void publishDue() {
        for (var task : schedules.due()) {
            try {
                schedules.publish(task);
            } catch (SiteException invalid) {
                // 业务校验失败需作者重新确认。版本若已变化，条件更新不会影响新预约。
                schedules.markFailed(task);
            } catch (RuntimeException transientFailure) {
                LOG.warn("Scheduled publication of article {} will retry ({})",
                        task.id(), transientFailure.getClass().getSimpleName());
            }
        }
    }
}
