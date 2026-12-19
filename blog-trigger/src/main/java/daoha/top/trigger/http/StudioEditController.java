package daoha.top.trigger.http;

import daoha.top.api.IStudioEditService;
import daoha.top.api.dto.StudioEditDTO.*;
import daoha.top.api.response.Response;
import daoha.top.domain.content.adapter.repository.IArticleHistory.Snapshot;
import daoha.top.domain.studioai.*;
import java.util.List;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/admin/ai")
public class StudioEditController implements IStudioEditService {
    private final AdminSession session;
    private final StudioEditService edits;
    private final StudioWebSearch search;
    public StudioEditController(AdminSession session,StudioEditService edits,StudioWebSearch search) {
        this.session=session; this.edits=edits; this.search=search;
    }

    @Override @PostMapping("/reviews")
    public Response<Preview> propose(@RequestBody Input input) {
        return ok(dto(edits.propose(session.currentId(),null,null,new ArticleEdit(input.operation(),input.fields()))));
    }
    @Override @GetMapping("/reviews/{id}")
    public Response<Preview> review(@PathVariable("id") long id) {
        return ok(dto(edits.preview(session.currentId(),id)));
    }
    @Override @PostMapping("/reviews/{id}/apply")
    public Response<Ticket> apply(@PathVariable("id") long id,@RequestBody Confirm input) {
        return ok(ticket(edits.apply(session.currentId(),id,input.version(),input.publicMedia())));
    }
    @Override @DeleteMapping("/reviews/{id}")
    public Response<Ticket> dismiss(@PathVariable("id") long id) {
        return ok(ticket(edits.dismiss(session.currentId(),id)));
    }
    @Override @GetMapping("/articles/{id}/versions")
    public Response<List<Revision>> versions(@PathVariable("id") long id,@RequestParam(name="before",required=false) Integer before) {
        return ok(edits.versions(session.currentId(),id,before).stream()
                .map(v -> new Revision(v.version(),v.title(),v.savedAt())).toList());
    }
    @Override @GetMapping("/pictures")
    public Response<List<Picture>> pictures(@RequestParam(name="q",defaultValue="") String q,
                                            @RequestParam(name="page",defaultValue="1") int page) {
        return ok(edits.pictures(session.currentId(),q,page).stream().map(this::picture).toList());
    }
    @Override @PostMapping("/search")
    public Response<List<Hit>> search(@RequestBody Search input) {
        session.currentId();
        return ok(search.search(input.query(),input.pictures()).stream()
                .map(h -> new Hit(h.title(),h.url(),h.description())).toList());
    }
    static Ticket ticket(StudioEditStore.Ticket t) {
        return new Ticket(t.id(),t.requestId(),t.operation(),t.state(),t.articleId(),t.version());
    }
    private Picture picture(StudioEditStore.Picture p) { return new Picture(p.id(),p.name(),p.visibility()); }
    private Preview dto(StudioEditService.Preview p) {
        return new Preview(ticket(p.ticket()),copy(p.before()),copy(p.after()),p.status(),
                p.expose().stream().map(this::picture).toList());
    }
    private Copy copy(Snapshot snapshot) {
        if (snapshot==null) return null;
        var c=snapshot.content();
        return new Copy(c.slug(),c.title(),c.summary(),c.bodyMarkdown(),c.articleType(),c.categoryId(),c.tags(),
                c.visibility(),c.contentDate(),snapshot.publishedAt(),c.coverMediaId(),c.featuredRank());
    }
    private <T> Response<T> ok(T data) { return new Response<>("0000","成功",data); }
    @ExceptionHandler(StudioAiModel.Unavailable.class)
    @ResponseStatus(org.springframework.http.HttpStatus.SERVICE_UNAVAILABLE)
    Response<Void> unavailable(StudioAiModel.Unavailable e) { return new Response<>("0503",e.getMessage(),null); }
}
