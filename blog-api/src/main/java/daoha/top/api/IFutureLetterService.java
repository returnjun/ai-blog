package daoha.top.api;

import daoha.top.api.response.Response;
import java.time.Instant;
import java.util.List;

public interface IFutureLetterService {
    record Schedule(String requestId, String subject, String body, String deliverAt) {}
    record Summary(long id, String subject, Instant deliverAt, Instant createdAt, String status, Instant sentAt) {}
    record Page(List<Summary> items, long total) {}
    record Detail(long id, String subject, Instant deliverAt, Instant createdAt, String status, Instant sentAt, String body) {}

    Response<Summary> schedule(Schedule input);
    Response<Page> list(int page, int pageSize);
    Response<Detail> open(long id);
    Response<Void> cancel(long id);
}
