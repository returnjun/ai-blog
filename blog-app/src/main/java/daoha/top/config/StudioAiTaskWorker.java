package daoha.top.config;

import daoha.top.domain.studioai.StudioAiService;
import daoha.top.domain.studioai.StudioAiStore;
import jakarta.annotation.PreDestroy;
import java.util.concurrent.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** The database owns the queue. Threads only hold work that they are executing now. */
@Component
@ConditionalOnProperty(name="personal-site.ai.tasks.worker-enabled",havingValue="true",matchIfMissing=true)
public class StudioAiTaskWorker {
    private static final Logger LOG=LoggerFactory.getLogger(StudioAiTaskWorker.class);
    private static final int CONCURRENCY=2;
    private final StudioAiStore store;
    private final StudioAiService service;
    private final Semaphore slots=new Semaphore(CONCURRENCY);
    private final ExecutorService workers=Executors.newFixedThreadPool(CONCURRENCY,task -> {
        var thread=new Thread(task,"studio-ai-generation");
        thread.setDaemon(true);
        return thread;
    });
    public StudioAiTaskWorker(StudioAiStore store,StudioAiService service) { this.store=store; this.service=service; }

    @Scheduled(initialDelayString="${personal-site.ai.tasks.poll-ms:1000}",fixedDelayString="${personal-site.ai.tasks.poll-ms:1000}")
    public void poll() {
        int free=slots.availablePermits();
        if(free==0 || workers.isShutdown()) return;
        for(var candidate:store.candidates(free)) {
            if(!slots.tryAcquire()) break;
            try {
                workers.execute(()->{
                    try {
                        var work=store.claim(candidate);
                        if(work!=null) service.execute(work);
                    } catch(RuntimeException e) {
                        // The service records a bounded user-facing error. Avoid logging prompts, files, or gateway payloads.
                        LOG.warn("Studio AI processing stopped for conversation {} ({})",candidate.conversationId(),e.getClass().getSimpleName());
                    } finally { slots.release(); }
                });
            } catch(RejectedExecutionException stopping) { slots.release(); return; }
        }
    }

    @PreDestroy public void stop() { workers.shutdownNow(); }
}
