package daoha.top.domain.letter.adapter.repository;

import daoha.top.domain.letter.model.entity.FutureLetter;
import daoha.top.domain.letter.model.entity.FutureLetter.Draft;
import daoha.top.domain.letter.model.entity.FutureLetter.Header;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface IFutureLetterRepository {
    boolean lockActiveReader(long reader);
    Instant now();
    Optional<FutureLetter> byRequest(long reader, UUID requestId);
    Header insert(long reader, Draft draft);
    List<Header> list(long reader, long offset, int size);
    long count(long reader);
    Optional<FutureLetter> find(long reader, long id);
    boolean cancelBeforeDelivery(long reader, long id);

    record Dispatch(long id, int attempt, String email, String subject, String body) {}
    Optional<Dispatch> claimNext();
    boolean finish(Dispatch task, boolean sent, int retryInSeconds);
}
