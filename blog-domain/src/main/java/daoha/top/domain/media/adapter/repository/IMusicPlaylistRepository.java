package daoha.top.domain.media.adapter.repository;

import daoha.top.domain.media.model.entity.MusicPlaylist;
import java.util.List;

public interface IMusicPlaylistRepository {
    MusicPlaylist playlist(long owner);
    List<MusicPlaylist.Source> sources(long owner);
    List<MusicPlaylist.Track> publicTracks();
    void save(long owner, MusicPlaylist next);
}
