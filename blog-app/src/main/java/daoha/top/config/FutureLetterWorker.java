package daoha.top.config;

import daoha.top.domain.letter.service.FutureLetterDelivery;
import jakarta.annotation.PreDestroy;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** 用独立的发送线程处理 SMTP，避免阻塞定时发文等其他调度任务。 */
@Component
@ConditionalOnProperty(name = "blog.future-letters.enabled", havingValue = "true", matchIfMissing = true)
public class FutureLetterWorker {
    private static final Logger LOG = LoggerFactory.getLogger(FutureLetterWorker.class);
    private final FutureLetterDelivery delivery;
    private final AtomicBoolean running = new AtomicBoolean();
    private final ExecutorService worker = Executors.newSingleThreadExecutor(task -> {
        var thread = new Thread(task, "future-letter-delivery");
        thread.setDaemon(true);
        return thread;
    });

    public FutureLetterWorker(FutureLetterDelivery delivery) { this.delivery = delivery; }

    @Scheduled(fixedDelayString = "${blog.future-letters.poll-ms:2000}")
    public void poll() {
        if (worker.isShutdown() || !running.compareAndSet(false, true)) return;
        worker.execute(() -> {
            try {
                for (int i = 0; i < 20 && !worker.isShutdown(); i++) {
                    if (!delivery.deliverNext()) break;
                }
            } catch (RuntimeException failure) {
                LOG.warn("未来信调度暂时不可用，下一轮重试，错误类型 {}", failure.getClass().getSimpleName());
            } finally {
                running.set(false);
            }
        });
    }

    @PreDestroy public void stop() { worker.shutdown(); }
}
