package daoha.top.trigger.http;

import daoha.top.api.IPhotoAlbumService;
import daoha.top.api.response.Response;
import daoha.top.domain.media.model.entity.PhotoAlbum;
import daoha.top.domain.media.service.PhotoAlbumService;
import daoha.top.types.exception.SiteException;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.List;
import java.util.Objects;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1")
public class PhotoAlbumController implements IPhotoAlbumService {
    private final PhotoAlbumService albums;
    private final AdminSession session;

    public PhotoAlbumController(PhotoAlbumService albums, AdminSession session) {
        this.albums = albums;
        this.session = session;
    }

    @Override @GetMapping("/albums")
    public Response<List<Summary>> publicList() {
        return ok(albums.publicList().stream().map(this::summary).toList());
    }

    @Override @GetMapping("/albums/{id}")
    public Response<Detail> published(@PathVariable("id") long id) {
        return ok(detail(albums.published(id)));
    }

    @GetMapping("/albums/{id}/photos/{mediaId}")
    public void image(@PathVariable("id") long id, @PathVariable("mediaId") long mediaId,
                      HttpServletResponse response) throws IOException {
        var file = albums.publicPhoto(id, mediaId);
        try (var stream = file.stream()) {
            response.setHeader("X-Content-Type-Options", "nosniff");
            response.setHeader("Content-Security-Policy", "default-src 'none'; sandbox");
            response.setHeader("Content-Disposition", "inline");
            response.setContentType(file.mime());
            response.setContentLengthLong(file.size());
            stream.transferTo(response.getOutputStream());
        }
    }

    @Override @GetMapping("/admin/albums")
    public Response<List<Summary>> ownedList() {
        return ok(albums.ownedList(session.currentId()).stream().map(this::summary).toList());
    }

    @Override @GetMapping("/admin/albums/{id}")
    public Response<Detail> owned(@PathVariable("id") long id) {
        return ok(detail(albums.owned(session.currentId(), id)));
    }

    @Override @PostMapping("/admin/albums")
    public Response<Detail> create(@RequestBody Save input) {
        return ok(detail(albums.create(session.currentId(), edit(input))));
    }

    @Override @PutMapping("/admin/albums/{id}")
    public Response<Detail> replace(@PathVariable("id") long id, @RequestBody Save input) {
        return ok(detail(albums.replace(session.currentId(), id, edit(input))));
    }

    @Override @DeleteMapping("/admin/albums/{id}")
    public Response<Void> remove(@PathVariable("id") long id, @RequestParam("version") Long version) {
        albums.remove(session.currentId(), id, version);
        return ok(null);
    }

    private PhotoAlbum.Edit edit(Save input) {
        if (input.photos() == null || input.photos().stream().anyMatch(Objects::isNull))
            throw SiteException.invalid("请提供有效的照片列表");
        var photos = input.photos().stream().map(p -> new PhotoAlbum.Photo(p.mediaId(), p.caption())).toList();
        return new PhotoAlbum.Edit(input.title(), input.description(), input.visibility(),
                input.coverMediaId(), photos, input.version(), input.publishPhotoIds());
    }
    private Summary summary(PhotoAlbum.Header h) {
        return new Summary(h.id(), h.title(), h.description(), h.visibility(), h.coverMediaId(),
                h.photoCount(), h.updatedAt(), h.version());
    }
    private Detail detail(PhotoAlbum album) {
        var h = album.header();
        var photos = album.photos().stream().map(p -> new Photo(p.mediaId(), p.caption())).toList();
        return new Detail(h.id(), h.title(), h.description(), h.visibility(), h.coverMediaId(),
                h.photoCount(), h.updatedAt(), h.version(), photos);
    }
    private <T> Response<T> ok(T data) { return new Response<>("0000", "成功", data); }
}
