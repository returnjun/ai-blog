package daoha.top.trigger.http;

import daoha.top.api.IAdminCommentService;
import daoha.top.api.dto.ArticleCommentDTO;
import daoha.top.api.dto.PageDTO;
import daoha.top.api.response.Response;
import daoha.top.domain.discussion.service.CommentService;
import org.springframework.web.bind.annotation.*;
import static daoha.top.trigger.http.CommentResponses.success;

/** 审核归属取自站主会话，站主只能管理自己文章下的讨论。 */
@RestController
@RequestMapping("/api/v1/admin")
public class AdminCommentController implements IAdminCommentService {
    private final CommentService comments;
    private final AdminSession session;

    public AdminCommentController(CommentService comments, AdminSession session) {
        this.comments = comments;
        this.session = session;
    }

    @Override @GetMapping("/comments")
    public Response<PageDTO<ArticleCommentDTO>> list(@RequestParam(name = "status", defaultValue = "PENDING") String status,
            @RequestParam(name = "page", defaultValue = "1") int page,
            @RequestParam(name = "pageSize", defaultValue = "20") int pageSize) {
        var result = comments.moderationQueue(session.currentId(), status, page, pageSize);
        return success(new PageDTO<>(result.items().stream().map(CommentResponses::dto).toList(), result.total()));
    }

    @Override @PutMapping("/comments/{id}/status")
    public Response<Void> moderate(@PathVariable("id") long id, @RequestBody ArticleCommentDTO.Moderation input) {
        comments.moderate(session.currentId(), id, input.status());
        return success(null);
    }

    @Override @GetMapping("/articles/{id}/comments/settings")
    public Response<ArticleCommentDTO.Settings> settings(@PathVariable("id") long id) {
        return success(new ArticleCommentDTO.Settings(comments.settings(session.currentId(), id)));
    }

    @Override @PutMapping("/articles/{id}/comments/settings")
    public Response<ArticleCommentDTO.Settings> configure(@PathVariable("id") long id,
            @RequestBody ArticleCommentDTO.Settings input) {
        return success(new ArticleCommentDTO.Settings(comments.configure(session.currentId(), id, input.open())));
    }
}
