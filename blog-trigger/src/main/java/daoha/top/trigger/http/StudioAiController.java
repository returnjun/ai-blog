package daoha.top.trigger.http;

import daoha.top.api.IStudioAiService;
import daoha.top.api.dto.StudioAiDTO.*;
import daoha.top.api.response.Response;
import daoha.top.domain.studioai.*;
import java.util.List;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/admin/ai/conversations")
public class StudioAiController implements IStudioAiService {
    private final AdminSession session;
    private final StudioAiService service;
    public StudioAiController(AdminSession session, StudioAiService service) {
        this.session = session;
        this.service = service;
    }

    @Override @GetMapping public Response<List<Conversation>> list() {
        return ok(service.list(session.currentId()).stream().map(this::dto).toList());
    }
    @Override @PostMapping public Response<Conversation> create() {
        return ok(dto(service.create(session.currentId())));
    }
    @Override @GetMapping("/{id}") public Response<Detail> detail(@PathVariable("id") long id) {
        return ok(dto(service.detail(session.currentId(), id)));
    }
    @Override @PostMapping("/{id}/messages") public Response<Detail> send(@PathVariable("id") long id, @RequestBody Send input) {
        return ok(dto(service.send(session.currentId(), id, input.requestId(), input.content(), input.mediaIds(), input.action(), input.articleType())));
    }

    @ExceptionHandler(StudioAiModel.Unavailable.class)
    ResponseEntity<Response<Void>> modelUnavailable(StudioAiModel.Unavailable error) {
        return ResponseEntity.status(503).body(new Response<>("0503",error.getMessage(),null));
    }
    private Conversation dto(StudioAiStore.Conversation c) { return new Conversation(c.id(), c.title(), c.updatedAt()); }
    private Detail dto(StudioAiService.Detail d) {
        var c = d.conversation();
        return new Detail(c.id(), c.title(), c.updatedAt(), d.messages().stream()
                .map(m -> new Message(m.id(), m.role(), m.content(), m.mediaIds(), m.articleSlug(), m.createdAt())).toList());
    }
    private <T> Response<T> ok(T value) { return new Response<>("0000", "成功", value); }
}
