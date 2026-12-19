package daoha.top.api;

import daoha.top.api.response.Response;
import java.util.List;
import java.util.Map;

public interface IMusicPlaylistService {
    record Song(long mediaId, String title, String artist) {}
    record SourceFile(long mediaId, String name, String visibility, String mime) {}
    record Editor(long version, List<Song> tracks, List<SourceFile> library) {}
    record Update(Long version, List<Song> tracks, Map<Long, String> visibilityChanges) {}

    Response<List<Song>> publicTracks();
    Response<Editor> editor();
    Response<Editor> replace(Update input);
}
