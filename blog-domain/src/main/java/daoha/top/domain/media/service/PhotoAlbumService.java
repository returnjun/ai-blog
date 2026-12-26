package daoha.top.domain.media.service;

import daoha.top.domain.activity.service.StudioActivityService;
import daoha.top.domain.media.adapter.repository.IMediaAssetRepository;
import daoha.top.domain.media.adapter.repository.IPhotoAlbumRepository;
import daoha.top.domain.media.model.entity.PhotoAlbum;
import daoha.top.domain.media.service.factory.FileStoreFactory;
import daoha.top.types.exception.SiteException;
import java.io.InputStream;
import java.util.List;
import java.util.Set;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class PhotoAlbumService {
    private static final Set<String> IMAGES = Set.of("image/jpeg", "image/png", "image/webp", "image/gif");
    private final IPhotoAlbumRepository albums;
    private final IMediaAssetRepository assets;
    private final FileStoreFactory stores;
    private final StudioActivityService activity;

    public PhotoAlbumService(IPhotoAlbumRepository albums, IMediaAssetRepository assets,
                             FileStoreFactory stores, StudioActivityService activity) {
        this.albums = albums;
        this.assets = assets;
        this.stores = stores;
        this.activity = activity;
    }

    public List<PhotoAlbum.Header> publicList() { return albums.publicList(); }
    public List<PhotoAlbum.Header> ownedList(long owner) { return albums.ownedList(owner); }

    // 封面和照片列表必须来自同一快照，防止恰好转私密时读到新添加的私密照片。
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public PhotoAlbum published(long id) {
        return albums.published(id).orElseThrow(() -> SiteException.notFound("相册不存在"));
    }
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public PhotoAlbum owned(long owner, long id) {
        return albums.owned(owner, id).orElseThrow(() -> SiteException.notFound("相册不存在"));
    }

    public record Download(String mime, long size, InputStream stream) {}
    public Download publicPhoto(long albumId, long mediaId) {
        var file = albums.publicPhoto(albumId, mediaId).filter(f -> IMAGES.contains(f.mime()))
                .orElseThrow(() -> SiteException.notFound("照片不存在"));
        var store = stores.forProvider(file.location().provider());
        return new Download(file.mime(), file.size(), store.open(file.location()));
    }

    @Transactional
    public PhotoAlbum create(long owner, PhotoAlbum.Edit edit) {
        if (edit.version() != null && edit.version() != 0) throw SiteException.invalid("新相册版本必须为 0");
        checkPhotos(owner, edit, null);
        long id = albums.create(owner, edit);
        activity.record(owner, "ALBUM_CREATE", id);
        return owned(owner, id);
    }
    @Transactional
    public PhotoAlbum replace(long owner, long id, PhotoAlbum.Edit edit) {
        var previous = checkVersion(owner, id, edit.version());
        checkPhotos(owner, edit, previous);
        albums.replace(owner, id, edit);
        activity.record(owner, "ALBUM_EDIT", id);
        return owned(owner, id);
    }
    @Transactional
    public void remove(long owner, long id, Long version) {
        checkVersion(owner, id, version);
        albums.remove(owner, id, version);
        activity.record(owner, "ALBUM_DELETE", id);
    }
    private PhotoAlbum checkVersion(long owner, long id, Long version) {
        var previous = owned(owner, id);
        if (version == null || version < 1) throw SiteException.invalid("请提供有效的相册版本");
        if (previous.header().version() != version) throw SiteException.conflict("相册已更新，请刷新后再操作");
        return previous;
    }
    private void checkPhotos(long owner, PhotoAlbum.Edit edit, PhotoAlbum previous) {
        // 按媒体 ID 升序锁定，与媒体库删除共用行锁。任何一张失败都不保存本次相册修改。
        for (long id : edit.validate(previous)) {
            var file = assets.lock(owner, id);
            if (file == null || !file.ready() || !IMAGES.contains(file.mime()))
                throw SiteException.invalid("请从自己的媒体库中选择已就绪的图片");
            if (!stores.isEnabled(file.location().provider()))
                throw SiteException.invalid("图片的存储方式尚未启用");
        }
    }
}
