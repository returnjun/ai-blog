package daoha.top.trigger.http;

import daoha.top.api.IProjectService;
import daoha.top.api.dto.PageDTO;
import daoha.top.api.dto.ProjectDTO;
import daoha.top.api.dto.ShowcaseVersionDTO;
import daoha.top.api.response.Response;
import daoha.top.domain.showcase.model.entity.Project;
import daoha.top.domain.showcase.model.entity.ShowcaseEntry;
import daoha.top.domain.publication.model.valobj.PublicationAction;
import daoha.top.domain.showcase.service.ProjectService;
import org.springframework.web.bind.annotation.*;

import java.util.Locale;

/** 作品目录入口，管理员归属始终取自服务端会话。 */
@RestController
public class ProjectController implements IProjectService {
    private static final String PUBLIC = "/api/v1/projects";
    private static final String ADMIN = "/api/v1/admin/projects";
    private final ProjectService service;
    private final AdminSession session;

    public ProjectController(ProjectService service, AdminSession session) {
        this.service = service;
        this.session = session;
    }

    @Override
    @GetMapping(PUBLIC)
    public Response<PageDTO<ProjectDTO.Public>> listPublic(
            @RequestParam(value = "developmentStage", required = false) String developmentStage,
            @RequestParam(value = "tech", required = false) String tech,
            @RequestParam(value = "page", defaultValue = "1") int page,
            @RequestParam(value = "size", defaultValue = "20") int size) {
        var result = service.listPublic(developmentStage, tech, page, size);
        return ok(new PageDTO<>(result.items().stream().map(this::publicDto).toList(), result.total()));
    }

    @Override
    @GetMapping(PUBLIC + "/{slug}")
    public Response<ProjectDTO.Public> publicDetail(@PathVariable("slug") String slug) {
        return ok(publicDto(service.publicBySlug(slug)));
    }

    @Override
    @GetMapping(ADMIN)
    public Response<PageDTO<ProjectDTO.Admin>> listOwned(
            @RequestParam(value = "inTrash", defaultValue = "false") boolean inTrash,
            @RequestParam(value = "page", defaultValue = "1") int page,
            @RequestParam(value = "size", defaultValue = "20") int size) {
        var result = service.listOwned(session.currentId(), inTrash, page, size);
        return ok(new PageDTO<>(result.items().stream().map(this::adminDto).toList(), result.total()));
    }

    @Override
    @GetMapping(ADMIN + "/{id}")
    public Response<ProjectDTO.Admin> ownedDetail(@PathVariable("id") long id) {
        return ok(adminDto(service.owned(session.currentId(), id)));
    }

    @Override
    @PostMapping(ADMIN)
    public Response<ProjectDTO.Admin> create(@RequestBody ProjectDTO.Edit request) {
        return ok(adminDto(service.create(session.currentId(), toDomain(request), request.publicationTime())));
    }

    @Override
    @PutMapping(ADMIN + "/{id}")
    public Response<ProjectDTO.Admin> update(@PathVariable("id") long id, @RequestBody ProjectDTO.Edit request) {
        return ok(adminDto(service.update(session.currentId(), id, request.version(), toDomain(request),
                request.publicationTime())));
    }

    @Override
    @PostMapping(ADMIN + "/{id}/{action:publish|offline|trash|restore}")
    public Response<ProjectDTO.Admin> change(@PathVariable("id") long id, @PathVariable("action") String action,
                                         @RequestBody ShowcaseVersionDTO request) {
        return ok(adminDto(service.change(session.currentId(), id, request.version(), PublicationAction.valueOf(action.toUpperCase(Locale.ROOT)))));
    }

    private Project toDomain(ProjectDTO.Edit request) {
        return new Project(request.name(), request.slug(), request.summary(),
                request.bodyMarkdown(), request.coverMediaId(),
                request.techStack(), request.repositoryUrl(), request.demoUrl(),
                request.developmentStage(), request.featuredRank(),
                request.sortOrder());
    }

    private ProjectDTO.Public publicDto(ShowcaseEntry<Project> item) {
        Project details = item.details();
        return new ProjectDTO.Public(item.id(), details.name(), details.slug(), details.summary(),
                details.bodyMarkdown(), details.coverMediaId(), details.techStack(),
                details.repositoryUrl(), details.demoUrl(),
                details.developmentStage(), details.featuredRank(),
                details.sortOrder(), item.publishedAt());
    }

    private ProjectDTO.Admin adminDto(ShowcaseEntry<Project> item) {
        Project details = item.details();
        return new ProjectDTO.Admin(item.id(), details.name(), details.slug(), details.summary(),
                details.bodyMarkdown(), details.coverMediaId(), details.techStack(),
                details.repositoryUrl(), details.demoUrl(),
                details.developmentStage(), details.featuredRank(),
                details.sortOrder(), item.status(), item.version(), item.deletedAt(),
                item.createdAt(), item.updatedAt(), item.publishedAt(), item.draftPublishedAt());
    }

    private <T> Response<T> ok(T data) {
        return new Response<>("0000", "成功", data);
    }
}
