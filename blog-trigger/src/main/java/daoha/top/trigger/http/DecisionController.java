package daoha.top.trigger.http;

import daoha.top.api.IDecisionService;
import daoha.top.api.dto.DecisionDTO;
import daoha.top.api.dto.PageDTO;
import daoha.top.api.response.Response;
import daoha.top.domain.decision.model.entity.Decision;
import daoha.top.domain.decision.model.entity.DecisionComment;
import daoha.top.domain.decision.model.valobj.DecisionAuthor;
import daoha.top.domain.decision.model.valobj.DecisionPhotos;
import daoha.top.domain.decision.service.DecisionBoardService;
import daoha.top.domain.identity.service.IdentityAccessException;
import daoha.top.types.exception.SiteException;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.IntStream;

@RestController
@RequestMapping("/api/v1/decisions")
public class DecisionController implements IDecisionService {
    private final DecisionBoardService board;
    private final ReaderSession readers;
    private final AdminSession admins;
    private final InteractionAuthorGuard authors;

    public DecisionController(DecisionBoardService board, ReaderSession readers, AdminSession admins,
                              InteractionAuthorGuard authors) {
        this.board = board;
        this.readers = readers;
        this.admins = admins;
        this.authors = authors;
    }

    @Override @GetMapping
    public Response<DecisionDTO.Board> list(@RequestParam(required = false) String from,
            @RequestParam(required = false) String date, @RequestParam(defaultValue = "false") boolean mine,
            @RequestParam(defaultValue = "1") int page, @RequestParam(defaultValue = "12") int pageSize,
            @RequestParam(required = false) String as) {
        var viewer = viewer(as, mine);
        var result = board.board(mine ? viewer.author : null, date, from, page, pageSize);
        var days = result.days().stream().map(day -> new DecisionDTO.Day(day.date(), day.count())).toList();
        var items = result.entries().items().stream().map(row -> viewer.entry(row)).toList();
        return ok(new DecisionDTO.Board(viewer.profile(), days, items, result.entries().total()));
    }

    @Override @PostMapping(consumes = "application/json")
    public Response<DecisionDTO> publish(@RequestBody DecisionDTO.Publish input, @RequestParam(required = false) String as) {
        return publish(viewer(as, true), input, new DecisionPhotos(List.of()));
    }

    @PostMapping(consumes = "multipart/form-data")
    public Response<DecisionDTO> publishImages(@RequestParam String date, @RequestParam String title,
            @RequestParam(required = false) String detail, @RequestParam("images") List<MultipartFile> files,
            @RequestParam(required = false) String as) throws IOException {
        var viewer = viewer(as, true);
        DecisionPhotos.checkSizes(files.stream().mapToLong(MultipartFile::getSize).toArray());
        var images = new ArrayList<byte[]>(files.size());
        for (var file : files) images.add(file.getBytes());
        return publish(viewer, new DecisionDTO.Publish(date, title, detail), new DecisionPhotos(images));
    }

    private Response<DecisionDTO> publish(Viewer viewer, DecisionDTO.Publish input, DecisionPhotos images) {
        return ok(viewer.entry(board.publish(viewer.author, input.date(), input.title(), input.detail(), images)));
    }

    @GetMapping("/{id}/images/{position}")
    public void image(@PathVariable long id, @PathVariable int position, HttpServletResponse response) throws IOException {
        var photo = board.photo(id, position);
        try (var stream = photo.content()) {
            response.setHeader("X-Content-Type-Options", "nosniff");
            response.setContentType(photo.mime());
            response.setContentLengthLong(photo.size());
            stream.transferTo(response.getOutputStream());
        }
    }

    @Override @DeleteMapping("/{id}")
    public Response<Void> withdraw(@PathVariable long id, @RequestParam(required = false) String as) {
        board.withdraw(viewer(as, true).author, id);
        return ok(null);
    }

    @Override @GetMapping("/{id}/comments")
    public Response<PageDTO<DecisionDTO.Comment>> comments(@PathVariable long id,
            @RequestParam(defaultValue = "1") int page, @RequestParam(defaultValue = "10") int pageSize,
            @RequestParam(required = false) String as) {
        var viewer = viewer(as, false);
        var messages = board.comments(id, page, pageSize);
        return ok(new PageDTO<>(messages.items().stream().map(viewer::comment).toList(), messages.total()));
    }

    @Override @PostMapping("/{id}/comments")
    public Response<DecisionDTO.Comment> comment(@PathVariable long id, @RequestBody DecisionDTO.Message input,
            @RequestParam(required = false) String as) {
        var viewer = viewer(as, true);
        return ok(viewer.comment(board.comment(viewer.author, id, input.body())));
    }

    @Override @DeleteMapping("/{id}/comments/{commentId}")
    public Response<Void> withdrawComment(@PathVariable long id, @PathVariable long commentId,
            @RequestParam(required = false) String as) {
        board.withdrawComment(viewer(as, true).author, id, commentId);
        return ok(null);
    }

    @ExceptionHandler(DecisionBoardService.RateExceeded.class)
    public ResponseEntity<Response<Void>> tooFrequent(DecisionBoardService.RateExceeded ex) {
        return ResponseEntity.status(429).header("Retry-After", "60").body(new Response<>("0429", ex.getMessage(), null));
    }

    // 只允许在本人持有的两个独立会话之间切换，提交指定身份失效时不回退到另一个账号。
    private Viewer viewer(String as, boolean required) {
        var reader = readers.current();
        var admin = admins.authenticated();
        DecisionAuthor member = reader == null ? null : new DecisionAuthor(reader.id(), null, reader.nickname());
        DecisionAuthor owner = admin == null ? null : new DecisionAuthor(null, admin.id(), admin.nickname());
        DecisionAuthor selected = switch (as == null ? "" : as) {
            case "READER" -> member;
            case "OWNER" -> owner;
            case "" -> member != null ? member : owner;
            default -> throw SiteException.invalid("发言身份无效");
        };
        if (selected == null && (required || as != null))
            throw new IdentityAccessException(IdentityAccessException.Reason.UNAUTHORIZED, "请先登录读者账号或站主账号");
        var viewer = new Viewer(selected, member != null && owner != null);
        authors.check(viewer.actorKey());
        return viewer;
    }

    private record Viewer(DecisionAuthor author, boolean switchable) {
        String actorKey() {
            if (author == null) return null;
            return author.isOwner() ? InteractionAuthorGuard.owner(author.adminId())
                    : InteractionAuthorGuard.reader(author.readerId());
        }

        DecisionDTO.Viewer profile() {
            if (author == null) return null;
            return new DecisionDTO.Viewer(author.nickname(), author.isOwner() ? "OWNER" : "READER", switchable, actorKey());
        }
        DecisionDTO.Author by(DecisionAuthor writer) {
            return new DecisionDTO.Author(writer.nickname(), writer.isOwner(), writer.sameAs(author),
                    author != null && author.mayRemove(writer));
        }
        DecisionDTO entry(Decision row) {
            return new DecisionDTO(row.id(), row.date().value(), row.title(), row.detail(), by(row.author()),
                    row.createdAt(), row.commentCount(), IntStream.rangeClosed(1, row.imageCount())
                    .mapToObj(i -> "/api/v1/decisions/" + row.id() + "/images/" + i).toList());
        }
        DecisionDTO.Comment comment(DecisionComment row) {
            return new DecisionDTO.Comment(row.id(), row.decisionId(), by(row.author()), row.body(), row.createdAt());
        }
    }

    private <T> Response<T> ok(T value) { return new Response<>("0000", "成功", value); }
}
