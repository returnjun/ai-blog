package daoha.top.domain.media.adapter.repository;

import daoha.top.domain.media.model.entity.MediaAsset;
import java.util.List;

public interface IMediaAssetRepository {
    String defaultProvider();
    long start(long owner, String key, String name, String mime);
    void complete(long owner, long id, long bytes);
    MediaAsset owned(long owner, long id);
    MediaAsset publicReady(long id);
    MediaAsset lock(long owner, long id);
    List<MediaAsset> list(long owner, long offset, int size);
    long count(long owner);
    boolean visibility(long owner, long id, String visibility);
    boolean markDeleting(long owner, long id);
    boolean remove(long owner, long id);
}
