package daoha.top.trigger.http;

import daoha.top.api.IStudioAiService;
import daoha.top.api.dto.StudioAiDTO.*;
import daoha.top.api.response.Response;
import daoha.top.domain.studioai.*;
import java.util.List;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/admin/ai")
public class StudioAiController implements IStudioAiService {
    private final AdminSession session;
    private final StudioAiService service;
    public StudioAiController(AdminSession session, StudioAiService service) {
        this.session = session;
        this.service = service;
    }

    @Override @GetMapping("/models") public Response<Models> models() {
        var catalog = service.models(session.currentId());
        return ok(new Models(catalog.defaultModel(), catalog.models(), catalog.lastUsedModel(), catalog.effectiveModel()));
    }
    @Override @GetMapping("/conversations") public Response<List<Conversation>> list() {
        return ok(service.list(session.currentId()).stream().map(this::dto).toList());
    }
    @Override @PostMapping("/conversations") public Response<Conversation> create() {
        return ok(dto(service.create(session.currentId())));
    }
    @Override @GetMapping("/conversations/{id}") public Response<Detail> detail(@PathVariable("id") long id) {
        return ok(dto(service.detail(session.currentId(), id)));
    }
    @Override @DeleteMapping("/conversations/{id}") public Response<Void> delete(@PathVariable("id") long id) {
        service.delete(session.currentId(), id);
        return ok(null);
    }
    @Override @PostMapping("/conversations/{id}/messages") public Response<Detail> send(@PathVariable("id") long id, @RequestBody Send input) {
        return ok(dto(service.send(session.currentId(), id, input.requestId(), input.content(), input.mediaIds(), input.attachmentIds(),
                input.action(), input.articleType(), input.model())));
    }

    @Override @PostMapping("/tasks") @ResponseStatus(org.springframework.http.HttpStatus.ACCEPTED)
    public Response<Task> submitFirst(@RequestBody Send input) { return submitTo(null,input); }
    @Override @GetMapping("/tasks/{key}")
    public Response<Task> firstTask(@PathVariable("key") String key) { return ok(dto(service.task(session.currentId(),null,key))); }
    @Override @PostMapping("/conversations/{id}/tasks") @ResponseStatus(org.springframework.http.HttpStatus.ACCEPTED)
    public Response<Task> submit(@PathVariable("id") long id,@RequestBody Send input) { return submitTo(id,input); }
    @Override @GetMapping("/conversations/{id}/tasks/{key}")
    public Response<Task> task(@PathVariable("id") long id,@PathVariable("key") String key) {
        return ok(dto(service.task(session.currentId(),id,key)));
    }
    @Override @PostMapping("/conversations/{id}/tasks/{key}/retry") @ResponseStatus(org.springframework.http.HttpStatus.ACCEPTED)
    public Response<Task> retry(@PathVariable("id") long id,@PathVariable("key") String key,@RequestBody Retry input) {
        return ok(dto(service.retry(session.currentId(),id,key,input.attempt())));
    }
    private Response<Task> submitTo(Long id,Send input) {
        return ok(dto(service.submit(session.currentId(),id,input.requestId(),input.content(),input.mediaIds(),
                input.attachmentIds(),input.action(),input.articleType(),input.model())));
    }
    private Task dto(StudioAiStore.Task t) {
        return t==null?null:new Task(t.conversationId(),t.requestId(),t.state(),t.action(),t.articleType(),t.model(),
                t.attempt(),t.error(),t.userMessageId(),t.assistantMessageId(),t.articleSlug(),t.submittedAt());
    }

    @ExceptionHandler(StudioAiModel.Unavailable.class)
    ResponseEntity<Response<Void>> modelUnavailable(StudioAiModel.Unavailable error) {
        return ResponseEntity.status(503).body(new Response<>("0503",error.getMessage(),null));
    }
    private Conversation dto(StudioAiStore.Conversation c) { return new Conversation(c.id(), c.title(), c.updatedAt()); }
    private Detail dto(StudioAiService.Detail d) {
        var c = d.conversation();
        return new Detail(c.id(), c.title(), c.updatedAt(), d.messages().stream()
                .map(m -> new Message(m.id(), m.role(), m.content(), m.mediaIds(), m.articleSlug(), m.createdAt(), m.model(),
                        m.attachmentIds().stream().map(d.files()::get).map(f -> new FileInfo(f.id(),f.name(),f.mime(),f.size())).toList(),m.requestId())).toList(),
                dto(d.latestTask()),d.failedTasks().stream().map(this::dto).toList(),
                d.reviews().stream().map(StudioEditController::ticket).toList());
    }
    private <T> Response<T> ok(T value) { return new Response<>("0000", "成功", value); }
}
