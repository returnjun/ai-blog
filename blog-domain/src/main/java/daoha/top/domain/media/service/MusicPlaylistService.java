package daoha.top.domain.media.service;

import daoha.top.domain.activity.service.StudioActivityService;
import daoha.top.domain.media.adapter.repository.IMediaAssetRepository;
import daoha.top.domain.media.adapter.repository.IMusicPlaylistRepository;
import daoha.top.domain.media.model.entity.MusicPlaylist;
import daoha.top.domain.media.model.entity.MusicPlaylist.Track;
import daoha.top.domain.media.service.factory.FileStoreFactory;
import daoha.top.types.exception.SiteException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.TreeSet;

@Service
public class MusicPlaylistService {
    private final IMusicPlaylistRepository playlists;
    private final IMediaAssetRepository assets;
    private final FileStoreFactory stores;
    private final StudioActivityService activity;

    public MusicPlaylistService(IMusicPlaylistRepository playlists, IMediaAssetRepository assets, FileStoreFactory stores,
                                StudioActivityService activity) {
        this.playlists = playlists;
        this.assets = assets;
        this.stores = stores;
        this.activity = activity;
    }

    public record Editor(MusicPlaylist playlist, List<MusicPlaylist.Source> library) {}

    public List<Track> publicTracks() {
        return playlists.publicTracks();
    }

    @Transactional(readOnly = true)
    public Editor editor(long owner) {
        return new Editor(playlists.playlist(owner), playlists.sources(owner));
    }

    @Transactional
    public Editor replace(long owner, Long version, List<Track> tracks, Map<Long, String> visibilityChanges) {
        if (version == null || version < 0 || version == Long.MAX_VALUE || tracks == null || tracks.size() > 200)
            throw SiteException.invalid("请提供有效的歌单版本，歌单最多 200 首");
        var ids = new TreeSet<Long>();
        for (var track : tracks) {
            if (track == null || !ids.add(track.mediaId())) throw SiteException.invalid("曲目为空或重复");
        }
        var changes = visibilityChanges == null ? Map.<Long, String>of() : visibilityChanges;
        if (!ids.containsAll(changes.keySet())) throw SiteException.invalid("只能调整歌单里音频的可见性");
        var normalized = tracks.stream().map(Track::normalized).toList();
        // Lock in media ID order, independent of playback order. Only apply explicit visibility edits.
        for (long id : ids) {
            var asset = assets.lock(owner, id);
            if (asset == null || !asset.ready() || !asset.mime().startsWith("audio/"))
                throw SiteException.invalid("请选用媒体库里可用的音频");
            if (!stores.isEnabled(asset.location().provider())) throw SiteException.invalid("此音频的存储方式尚未启用");
            if (changes.containsKey(id)) {
                String access = changes.get(id);
                if (!"PUBLIC".equals(access) && !"PRIVATE".equals(access)) throw SiteException.invalid("访问范围无效");
                if (!asset.visibility().equals(access) && !assets.visibility(owner, id, access))
                    throw SiteException.conflict("音频状态已改变，请重新读取歌单");
            }
        }
        playlists.save(owner, new MusicPlaylist(version + 1, normalized));
        activity.record(owner, "MUSIC_SAVE", null);
        return editor(owner);
    }
}
