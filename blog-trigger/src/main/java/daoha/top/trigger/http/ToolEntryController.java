package daoha.top.trigger.http;

import daoha.top.api.IToolEntryService;
import daoha.top.api.dto.PageDTO;
import daoha.top.api.dto.ToolEntryDTO;
import daoha.top.api.dto.ShowcaseVersionDTO;
import daoha.top.api.response.Response;
import daoha.top.domain.showcase.model.entity.ToolEntry;
import daoha.top.domain.showcase.model.entity.ShowcaseEntry;
import daoha.top.domain.publication.model.valobj.PublicationAction;
import daoha.top.domain.showcase.service.ToolEntryService;
import org.springframework.web.bind.annotation.*;

import java.util.Locale;

/** 工具目录入口，管理员归属始终取自服务端会话。 */
@RestController
public class ToolEntryController implements IToolEntryService {
    private static final String PUBLIC = "/api/v1/tools";
    private static final String ADMIN = "/api/v1/admin/tools";
    private final ToolEntryService service;
    private final AdminSession session;

    public ToolEntryController(ToolEntryService service, AdminSession session) {
        this.service = service;
        this.session = session;
    }

    @Override
    @GetMapping(PUBLIC)
    public Response<PageDTO<ToolEntryDTO.Public>> listPublic(
            @RequestParam(value = "page", defaultValue = "1") int page,
            @RequestParam(value = "size", defaultValue = "20") int size) {
        var result = service.listPublic(page, size);
        return ok(new PageDTO<>(result.items().stream().map(this::publicDto).toList(), result.total()));
    }

    @Override
    @GetMapping(PUBLIC + "/{slug}")
    public Response<ToolEntryDTO.Public> publicDetail(@PathVariable("slug") String slug) {
        return ok(publicDto(service.publicBySlug(slug)));
    }

    @Override
    @GetMapping(ADMIN)
    public Response<PageDTO<ToolEntryDTO.Admin>> listOwned(
            @RequestParam(value = "inTrash", defaultValue = "false") boolean inTrash,
            @RequestParam(value = "page", defaultValue = "1") int page,
            @RequestParam(value = "size", defaultValue = "20") int size) {
        var result = service.listOwned(session.currentId(), inTrash, page, size);
        return ok(new PageDTO<>(result.items().stream().map(this::adminDto).toList(), result.total()));
    }

    @Override
    @GetMapping(ADMIN + "/{id}")
    public Response<ToolEntryDTO.Admin> ownedDetail(@PathVariable("id") long id) {
        return ok(adminDto(service.owned(session.currentId(), id)));
    }

    @Override
    @PostMapping(ADMIN)
    public Response<ToolEntryDTO.Admin> create(@RequestBody ToolEntryDTO.Edit request) {
        return ok(adminDto(service.create(session.currentId(), toDomain(request), request.publicationTime())));
    }

    @Override
    @PutMapping(ADMIN + "/{id}")
    public Response<ToolEntryDTO.Admin> update(@PathVariable("id") long id, @RequestBody ToolEntryDTO.Edit request) {
        return ok(adminDto(service.update(session.currentId(), id, request.version(), toDomain(request),
                request.publicationTime())));
    }

    @Override
    @PostMapping(ADMIN + "/{id}/{action:publish|offline|trash|restore}")
    public Response<ToolEntryDTO.Admin> change(@PathVariable("id") long id, @PathVariable("action") String action,
                                         @RequestBody ShowcaseVersionDTO request) {
        return ok(adminDto(service.change(session.currentId(), id, request.version(), PublicationAction.valueOf(action.toUpperCase(Locale.ROOT)))));
    }

    private ToolEntry toDomain(ToolEntryDTO.Edit request) {
        return new ToolEntry(request.name(), request.slug(), request.description(),
                request.iconMediaId(), request.entryUrl(), request.visibility(),
                request.sortOrder());
    }

    private ToolEntryDTO.Public publicDto(ShowcaseEntry<ToolEntry> item) {
        ToolEntry details = item.details();
        return new ToolEntryDTO.Public(item.id(), details.name(), details.slug(), details.description(),
                details.iconMediaId(), details.entryUrl(), details.sortOrder(), item.publishedAt());
    }

    private ToolEntryDTO.Admin adminDto(ShowcaseEntry<ToolEntry> item) {
        ToolEntry details = item.details();
        return new ToolEntryDTO.Admin(item.id(), details.name(), details.slug(), details.description(),
                details.iconMediaId(), details.entryUrl(), details.visibility(),
                details.sortOrder(), item.status(), item.version(), item.deletedAt(),
                item.createdAt(), item.updatedAt(), item.publishedAt(), item.draftPublishedAt());
    }

    private <T> Response<T> ok(T data) {
        return new Response<>("0000", "成功", data);
    }
}
