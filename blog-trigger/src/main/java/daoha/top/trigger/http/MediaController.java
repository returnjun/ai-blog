package daoha.top.trigger.http;

import daoha.top.api.IMediaService;
import daoha.top.api.dto.PageDTO;
import daoha.top.api.response.Response;
import daoha.top.domain.media.model.entity.MediaAsset;
import daoha.top.domain.media.service.MediaLibraryService;
import java.io.*;
import java.nio.charset.StandardCharsets;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.util.StreamUtils;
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
    @PostMapping(value="/api/v1/admin/music/upload", consumes=MediaType.MULTIPART_FORM_DATA_VALUE)
    public Response<Media> uploadAudio(@RequestParam("file") MultipartFile file) throws IOException {
        try (var data = file.getInputStream()) {
            return ok(view(library.uploadAudio(session.currentId(), file.getOriginalFilename(), data)));
        }
    }
    @PostMapping("/api/v1/admin/music/extract/{id}")
    public Response<Media> extractMusic(@PathVariable long id) {
        return ok(view(library.extractMusic(session.currentId(), id)));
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
    public void download(@PathVariable long id, HttpServletRequest request, HttpServletResponse response) throws IOException {
        var file = open(id);
        try (var input = file.input()) {
            boolean audio = java.util.Set.of("audio/mpeg", "audio/mp4", "audio/wav", "audio/ogg", "audio/flac").contains(file.mime());
            boolean inline = audio || java.util.Set.of("image/png","image/jpeg","image/webp","image/gif","video/mp4").contains(file.mime());
            var disposition = (inline ? ContentDisposition.inline() : ContentDisposition.attachment())
                    .filename(file.name(),StandardCharsets.UTF_8).build();
            response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
            response.setHeader("X-Content-Type-Options", "nosniff");
            response.setHeader("Content-Security-Policy", "default-src 'none'; sandbox");
            response.setHeader(HttpHeaders.CONTENT_DISPOSITION, disposition.toString());
            response.setContentType(inline ? file.mime() : MediaType.APPLICATION_OCTET_STREAM_VALUE);
            if (audio) response.setHeader(HttpHeaders.ACCEPT_RANGES, "bytes");
            String range = request.getHeader(HttpHeaders.RANGE);
            if (audio && range != null && request.getHeader(HttpHeaders.IF_RANGE) == null && !"HEAD".equals(request.getMethod())) {
                long start, end;
                try {
                    var ranges = HttpRange.parseRanges(range);
                    if (ranges.size() != 1) throw new IllegalArgumentException();
                    start = ranges.get(0).getRangeStart(file.size());
                    end = ranges.get(0).getRangeEnd(file.size());
                    if (start < 0 || start > end || start >= file.size()) throw new IllegalArgumentException();
                } catch (IllegalArgumentException invalid) {
                    response.setStatus(HttpServletResponse.SC_REQUESTED_RANGE_NOT_SATISFIABLE);
                    response.setHeader(HttpHeaders.CONTENT_RANGE, "bytes */" + file.size());
                    return;
                }
                response.setStatus(HttpServletResponse.SC_PARTIAL_CONTENT);
                response.setHeader(HttpHeaders.CONTENT_RANGE, "bytes " + start + "-" + end + "/" + file.size());
                response.setContentLengthLong(end - start + 1);
                StreamUtils.copyRange(input, response.getOutputStream(), start, end);
                return;
            }
            response.setContentLengthLong(file.size());
            if (!"HEAD".equals(request.getMethod())) input.transferTo(response.getOutputStream());
        }
    }
    private Media view(MediaAsset m) { return new Media(m.id(),m.name(),m.mime(),m.size(),m.visibility(),m.status()); }
    private <T> Response<T> ok(T value) { return new Response<>("0000","成功",value); }
}
