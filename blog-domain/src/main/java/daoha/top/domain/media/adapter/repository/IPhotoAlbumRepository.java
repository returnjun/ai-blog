package daoha.top.domain.media.adapter.repository;

import daoha.top.domain.media.model.entity.PhotoAlbum;
import daoha.top.domain.media.model.valobj.StorageLocation;
import java.util.List;
import java.util.Optional;

public interface IPhotoAlbumRepository {
    record File(String mime, long size, StorageLocation location) {}
    List<PhotoAlbum.Header> publicList();
    List<PhotoAlbum.Header> ownedList(long owner);
    Optional<PhotoAlbum> published(long id);
    Optional<PhotoAlbum> owned(long owner, long id);
    Optional<File> publicPhoto(long albumId, long mediaId);
    long create(long owner, PhotoAlbum.Edit edit);
    void replace(long owner, long id, PhotoAlbum.Edit edit);
    void remove(long owner, long id, long version);
}
