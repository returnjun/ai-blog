package daoha.top.api.dto;

import java.time.Instant;
import java.util.List;

public final class StudioAiDTO {
    private StudioAiDTO() {}
    public record Send(String requestId, String content, List<Long> mediaIds, String action, String articleType) {}
    public record Conversation(long id, String title, Instant updatedAt) {}
    public record Message(long id, String role, String content, List<Long> mediaIds, String articleSlug, Instant createdAt) {}
    public record Detail(long id, String title, Instant updatedAt, List<Message> messages) {}
}
