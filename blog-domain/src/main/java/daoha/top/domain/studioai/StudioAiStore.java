package daoha.top.domain.studioai;

import java.time.Instant;
import java.util.List;

public interface StudioAiStore {
    record Conversation(long id, String title, Instant updatedAt) {}
    record Message(long id, String role, String content, List<Long> mediaIds, List<Long> attachmentIds, String articleSlug, Instant createdAt, String model, String requestId) {}
    record Turn(String state, String lease, String model) {}

    record Task(long conversationId, String requestId, String state, String action, String articleType, String model,
                int attempt, String error, long userMessageId, Long assistantMessageId, String articleSlug, Instant submittedAt) {}
    record Work(long owner, long conversationId, String requestId, String text, List<Long> images, List<Long> files,
                String action, String articleType, String model, String lease) {}
    record Candidate(long owner,long conversationId,String requestId) {}

    Long initialId(long owner, String key);
    long initialConversation(long owner, String key);
    Turn enqueue(long owner,long id,String key,String text,List<Long> media,List<Long> files,String action,String type,
                 String requestedModel,String resolvedModel);
    Task task(long owner,long id,String key);
    List<Task> tasks(long owner,long id);
    Task retry(long owner,long id,String key,int attempt,String fallbackModel);
    List<Candidate> candidates(int limit);
    Work claim(Candidate candidate);
    void fail(long owner,long id,String key,String lease,String error);

    Conversation create(long owner);
    List<Conversation> list(long owner);
    /** Remove this owner's conversation and its private files atomically, only when no task is active. */
    void deleteIdleConversation(long owner, long id);
    Conversation get(long owner, long id);
    List<Message> history(long owner, long id);
    /** Ascending message IDs, exclusive cursor. Limit is between 1 and 100. */
    List<Message> history(long owner, long id, long afterMessageId, int limit);
    /** Most recently completed pairs in completion order, each user message followed by its answer. */
    List<Message> recentCompleted(long owner, long id, int limit);
    /** Search completed turns in this conversation. Each match has a cursor for reading its full message. */
    String searchMemory(long owner, long id, String query, int page);

    String storedModel(long owner, long id, String requestId);
    /** Model on this owner's most recent successful assistant reply across all conversations, if recorded. */
    String lastUsedModel(long owner);
    Turn begin(long owner, long id, String requestId, String text, List<Long> mediaIds, String action, String articleType,
               String requestedModel, String resolvedModel);
    Turn begin(long owner, long id, String requestId, String text, List<Long> mediaIds, List<Long> attachmentIds, String action, String articleType,
               String requestedModel, String resolvedModel);
    void finish(long owner, long id, String requestId, String lease, String text, String articleSlug);
    void finish(long owner, long id, String requestId, String lease, String text, String articleSlug,
                StudioAgent.State state);
    StudioAgent.State agentState(long owner, long id, String requestId);
    void fail(long owner, long id, String requestId, String lease);

    /** All statuses for this owner. An empty query lists articles. Page numbering starts at 1. */
    String searchArticles(long owner, String query, int page);
    /** Zero-based offset counts Unicode code points. Use nextOffset from the result to continue. */
    String readArticle(long owner, long articleId, int offset);
    String searchProjects(long owner, String query, int page);
    String readProject(long owner, long projectId, int offset);
    String searchCatalogTools(long owner, String query, int page);
    String readCatalogTool(long owner, long toolId, int offset);
}
