package daoha.top.config;

import daoha.top.domain.studioai.StudioEditService;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class StudioEditMaintenance {
    private final StudioEditService edits;
    public StudioEditMaintenance(StudioEditService edits) { this.edits = edits; }

    @Scheduled(initialDelay = 600_000, fixedDelay = 3_600_000)
    public void purge() { edits.expire(); }
}
