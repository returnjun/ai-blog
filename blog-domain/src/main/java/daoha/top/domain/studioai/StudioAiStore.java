package daoha.top.domain.studioai;

import java.time.Instant;
import java.util.List;

public interface StudioAiStore {
    record Conversation(long id, String title, Instant updatedAt) {}
    record Message(long id, String role, String content, List<Long> mediaIds, String articleSlug, Instant createdAt) {}
    record Turn(String state, String lease) {}

    Conversation create(long owner);
    List<Conversation> list(long owner);
    Conversation get(long owner, long id);
    List<Message> history(long owner, long id);
    /** Ascending message IDs, exclusive cursor. Limit is between 1 and 100. */
    List<Message> history(long owner, long id, long afterMessageId, int limit);
    /** Most recently completed pairs in completion order, each user message followed by its answer. */
    List<Message> recentCompleted(long owner, long id, int limit);
    /** Search completed turns in this conversation. Each match has a cursor for reading its full message. */
    String searchMemory(long owner, long id, String query, int page);

    Turn begin(long owner, long id, String requestId, String text, List<Long> mediaIds, String action, String articleType);
    void finish(long owner, long id, String requestId, String lease, String text, String articleSlug);
    void fail(long owner, long id, String requestId, String lease);

    /** All statuses for this owner. An empty query lists articles. Page numbering starts at 1. */
    String searchArticles(long owner, String query, int page);
    /** Zero-based offset counts Unicode code points. Use nextOffset from the result to continue. */
    String readArticle(long owner, long articleId, int offset);
    String searchProjects(long owner, String query, int page);
    String readProject(long owner, long projectId, int offset);
}
