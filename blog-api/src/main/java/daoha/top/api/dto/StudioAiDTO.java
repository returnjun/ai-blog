package daoha.top.api.dto;

import java.time.Instant;
import java.util.List;

public final class StudioAiDTO {
    private StudioAiDTO() {}
    public record Models(String defaultModel, List<String> models, String lastUsedModel, String effectiveModel) {}
    public record Send(String requestId, String content, List<Long> mediaIds, String action, String articleType,
                       String model, List<Long> attachmentIds) {}
    public record FileInfo(long id, String name, String mime, long size) {}
    public record Conversation(long id, String title, Instant updatedAt) {}
    public record Message(long id, String role, String content, List<Long> mediaIds, String articleSlug, Instant createdAt,
                          String model, List<FileInfo> attachments, String requestId) {}
    public record Task(long conversationId, String requestId, String state, String action, String articleType, String model,
                       int attempt, String error, long userMessageId, Long assistantMessageId, String articleSlug, Instant submittedAt) {}
    public record Retry(Integer attempt) {}
    public record Detail(long id, String title, Instant updatedAt, List<Message> messages, Task latestTask,
                         List<Task> failedTasks,List<StudioEditDTO.Ticket> reviews) {}
}
