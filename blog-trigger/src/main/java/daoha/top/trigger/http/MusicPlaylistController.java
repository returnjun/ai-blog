package daoha.top.trigger.http;

import daoha.top.api.IMusicPlaylistService;
import daoha.top.api.response.Response;
import daoha.top.domain.media.model.entity.MusicPlaylist.Track;
import daoha.top.domain.media.service.MusicPlaylistService;
import daoha.top.types.exception.SiteException;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Objects;

@RestController
@RequestMapping("/api/v1")
public class MusicPlaylistController implements IMusicPlaylistService {
    private final MusicPlaylistService music;
    private final AdminSession session;

    public MusicPlaylistController(MusicPlaylistService music, AdminSession session) {
        this.music = music;
        this.session = session;
    }

    @Override @GetMapping("/music")
    public Response<List<Song>> publicTracks() {
        return new Response<>("0000", "成功", songs(music.publicTracks()));
    }

    @Override @GetMapping("/admin/music")
    public Response<Editor> editor() {
        return response(music.editor(session.currentId()));
    }

    @Override @PutMapping("/admin/music")
    public Response<Editor> replace(@RequestBody Update input) {
        if (input.tracks() == null || input.tracks().stream().anyMatch(Objects::isNull))
            throw SiteException.invalid("请提供有效的曲目列表");
        var tracks = input.tracks().stream().map(s -> new Track(s.mediaId(), s.title(), s.artist())).toList();
        return response(music.replace(session.currentId(), input.version(), tracks, input.visibilityChanges()));
    }

    private List<Song> songs(List<Track> tracks) {
        return tracks.stream().map(t -> new Song(t.mediaId(), t.title(), t.artist())).toList();
    }

    private Response<Editor> response(MusicPlaylistService.Editor state) {
        var files = state.library().stream().map(a -> new SourceFile(a.mediaId(), a.name(), a.visibility(), a.mime())).toList();
        return new Response<>("0000", "成功", new Editor(state.playlist().version(), songs(state.playlist().tracks()), files));
    }
}
