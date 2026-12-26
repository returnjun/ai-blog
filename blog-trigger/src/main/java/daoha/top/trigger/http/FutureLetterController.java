package daoha.top.trigger.http;

import daoha.top.api.IFutureLetterService;
import daoha.top.api.response.Response;
import daoha.top.domain.letter.model.entity.FutureLetter.Draft;
import daoha.top.domain.letter.model.entity.FutureLetter.Header;
import daoha.top.domain.letter.service.FutureLetterService;
import daoha.top.types.exception.SiteException;
import java.time.DateTimeException;
import java.time.Instant;
import java.util.UUID;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/reader/future-letters")
public class FutureLetterController implements IFutureLetterService {
    private final ReaderSession session;
    private final FutureLetterService letters;
    private final InteractionAuthorGuard authors;

    public FutureLetterController(ReaderSession session, FutureLetterService letters, InteractionAuthorGuard authors) {
        this.session = session;
        this.letters = letters;
        this.authors = authors;
    }

    private long currentReader() {
        long reader = session.requireReaderId();
        authors.check(InteractionAuthorGuard.reader(reader));
        return reader;
    }

    @Override @PostMapping
    public Response<Summary> schedule(@RequestBody Schedule input) {
        long reader = currentReader();
        UUID requestId;
        try {
            requestId = UUID.fromString(input.requestId() == null ? "" : input.requestId());
            if (!requestId.toString().equalsIgnoreCase(input.requestId())) throw new IllegalArgumentException();
        } catch (IllegalArgumentException invalid) {
            throw SiteException.invalid("请求标识必须是 UUID");
        }
        Instant time;
        try {
            time = Instant.parse(input.deliverAt() == null ? "" : input.deliverAt());
        } catch (DateTimeException invalid) {
            throw SiteException.invalid("请提供含时区的 ISO 投递时间");
        }
        return ok(summary(letters.schedule(reader, new Draft(requestId, input.subject(), input.body(), time))));
    }

    @Override @GetMapping
    public Response<Page> list(@RequestParam(name="page", defaultValue="1") int page,
                               @RequestParam(name="pageSize", defaultValue="10") int pageSize) {
        var result = letters.list(currentReader(), page, pageSize);
        return ok(new Page(result.items().stream().map(this::summary).toList(), result.total()));
    }

    @Override @GetMapping("/{id}")
    public Response<Detail> open(@PathVariable("id") long id) {
        var letter = letters.open(currentReader(), id);
        var h = letter.header();
        return ok(new Detail(h.id(), h.subject(), h.deliverAt(), h.createdAt(), h.status().name(), h.sentAt(), letter.body()));
    }

    @Override @DeleteMapping("/{id}")
    public Response<Void> cancel(@PathVariable("id") long id) {
        letters.cancel(currentReader(), id);
        return ok(null);
    }

    private Summary summary(Header h) {
        return new Summary(h.id(), h.subject(), h.deliverAt(), h.createdAt(), h.status().name(), h.sentAt());
    }
    private <T> Response<T> ok(T data) { return new Response<>("0000", "成功", data); }
}
