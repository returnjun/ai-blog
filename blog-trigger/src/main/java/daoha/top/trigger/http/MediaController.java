package daoha.top.trigger.http;

import daoha.top.api.IMediaService;
import daoha.top.api.dto.PageDTO;
import daoha.top.api.response.Response;
import daoha.top.domain.media.model.entity.MediaAsset;
import daoha.top.domain.media.service.MediaLibraryService;
import java.io.*;
import java.nio.charset.StandardCharsets;
import org.springframework.core.io.InputStreamResource;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

@RestController
public class MediaController implements IMediaService {
    private final MediaLibraryService library;
    private final AdminSession session;
    public MediaController(MediaLibraryService library, AdminSession session) { this.library = library; this.session = session; }

    @PostMapping(value="/api/v1/admin/media", consumes=MediaType.MULTIPART_FORM_DATA_VALUE)
    public Response<Media> uploadForm(@RequestParam("file") MultipartFile file) throws IOException {
        try (InputStream data = file.getInputStream()) { return upload(file.getOriginalFilename(), data); }
    }
    public Response<Media> upload(String name, InputStream data) {
        return ok(view(library.upload(session.currentId(),name,data)));
    }
    @GetMapping("/api/v1/admin/media")
    public Response<PageDTO<Media>> list(@RequestParam(defaultValue="1") int page,@RequestParam(defaultValue="20") int size) {
        var result = library.list(session.currentId(),page,size);
        return ok(new PageDTO<>(result.items().stream().map(this::view).toList(), result.total()));
    }
    @PutMapping("/api/v1/admin/media/{id}/visibility")
    public Response<Media> setVisibility(@PathVariable long id,@RequestBody Access input) {
        return ok(view(library.visibility(session.currentId(),id,input.visibility())));
    }
    @DeleteMapping("/api/v1/admin/media/{id}")
    public Response<Void> remove(@PathVariable long id) {
        library.delete(session.currentId(),id);
        return ok(null);
    }
    public FileContent open(long id) {
        var result = library.open(session.optionalId(),id);
        return new FileContent(result.asset().name(),result.asset().mime(),result.asset().size(),result.stream());
    }
    @GetMapping("/media/{id}")
    public ResponseEntity<InputStreamResource> download(@PathVariable long id) {
        var file = open(id);
        boolean inline = java.util.Set.of("image/png","image/jpeg","image/webp","image/gif","video/mp4").contains(file.mime());
        var disposition = (inline ? ContentDisposition.inline() : ContentDisposition.attachment())
                .filename(file.name(),StandardCharsets.UTF_8).build();
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .header("X-Content-Type-Options","nosniff").header("Content-Security-Policy","default-src 'none'; sandbox")
                .header(HttpHeaders.CONTENT_DISPOSITION,disposition.toString())
                .contentType(inline ? MediaType.parseMediaType(file.mime()) : MediaType.APPLICATION_OCTET_STREAM)
                .contentLength(file.size()).body(new InputStreamResource(file.input()));
    }
    private Media view(MediaAsset m) { return new Media(m.id(),m.name(),m.mime(),m.size(),m.visibility(),m.status()); }
    private <T> Response<T> ok(T value) { return new Response<>("0000","成功",value); }
}
