package daoha.top.trigger.http;

import daoha.top.api.IArticleCommentService;
import daoha.top.api.dto.ArticleCommentDTO;
import daoha.top.api.response.Response;
import daoha.top.domain.discussion.service.CommentRateExceeded;
import daoha.top.domain.discussion.service.CommentService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import static daoha.top.trigger.http.CommentResponses.dto;
import static daoha.top.trigger.http.CommentResponses.success;

/** 公开列表和读者个人记录拥有不同地址，不会把个人待审状态混入访客列表。 */
@RestController
@RequestMapping("/api/v1")
public class ArticleCommentController implements IArticleCommentService {
    private final CommentService comments;
    private final ReaderSession session;
    private final InteractionAuthorGuard authors;

    public ArticleCommentController(CommentService comments, ReaderSession session, InteractionAuthorGuard authors) {
        this.comments = comments;
        this.session = session;
        this.authors = authors;
    }

    private long currentReaderId() {
        long id = session.requireReaderId();
        authors.check(InteractionAuthorGuard.reader(id));
        return id;
    }

    @Override @GetMapping("/articles/{slug}/comments")
    public Response<ArticleCommentDTO.Thread> list(@PathVariable("slug") String slug,
            @RequestParam(name = "page", defaultValue = "1") int page,
            @RequestParam(name = "pageSize", defaultValue = "20") int pageSize) {
        return thread(comments.list(slug, null, page, pageSize), page, pageSize);
    }

    @Override @GetMapping("/reader/articles/{slug}/comments")
    public Response<ArticleCommentDTO.Thread> mine(@PathVariable("slug") String slug,
            @RequestParam(name = "page", defaultValue = "1") int page,
            @RequestParam(name = "pageSize", defaultValue = "20") int pageSize) {
        return thread(comments.list(slug, currentReaderId(), page, pageSize), page, pageSize);
    }

    @Override @PostMapping("/reader/articles/{slug}/comments")
    public Response<ArticleCommentDTO> submit(@PathVariable("slug") String slug, @RequestBody ArticleCommentDTO.Write input) {
        return success(dto(comments.submit(slug, currentReaderId(), input.body())));
    }

    @Override @DeleteMapping("/reader/comments/{id}")
    public Response<Void> withdraw(@PathVariable("id") long id) {
        comments.withdraw(currentReaderId(), id);
        return success(null);
    }

    @ExceptionHandler(CommentRateExceeded.class)
    public ResponseEntity<Response<Void>> tooFrequent(CommentRateExceeded error) {
        return ResponseEntity.status(429).header("Retry-After", "60").body(new Response<>("0429", error.getMessage(), null));
    }

    private Response<ArticleCommentDTO.Thread> thread(CommentService.ThreadPage result, int page, int size) {
        var items = result.comments().items().stream().map(CommentResponses::dto).toList();
        return success(new ArticleCommentDTO.Thread(result.open(), result.comments().total(), page, size, items));
    }

}
