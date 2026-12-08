package daoha.top.config;

import daoha.top.domain.studioai.StudioAiAttachments;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class StudioAiAttachmentMaintenance {
    private final StudioAiAttachments attachments;
    public StudioAiAttachmentMaintenance(StudioAiAttachments attachments) { this.attachments = attachments; }

    @Scheduled(initialDelay = 300_000, fixedDelay = 300_000)
    public void purgeAbandonedUploads() { attachments.purgeExpired(); }
}
