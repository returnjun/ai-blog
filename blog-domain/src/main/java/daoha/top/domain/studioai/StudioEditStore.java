package daoha.top.domain.studioai;

import daoha.top.domain.content.adapter.repository.IArticleHistory.Snapshot;
import java.util.List;

public interface StudioEditStore {
    record Ticket(long id, String requestId, String operation, String state, Long articleId, Integer version) {}
    record Review(Ticket ticket, Snapshot proposed) {}
    record Picture(long id, String name, String visibility) {}
    long create(long owner, Long conversation, String request, String operation, Long article, Integer version, Snapshot proposal);
    Review get(long owner, long reviewId, boolean lock);
    List<Ticket> byConversation(long owner, long conversation);
    void finish(long owner, long id, Long article, Integer resultVersion);
    List<Picture> pictures(long owner, String query, int page);
    void expire();
}
