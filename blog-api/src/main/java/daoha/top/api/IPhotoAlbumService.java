package daoha.top.api;

import daoha.top.api.response.Response;
import java.time.Instant;
import java.util.List;

public interface IPhotoAlbumService {
    record Photo(long mediaId, String caption) {}
    record Summary(long id, String title, String description, String visibility, Long coverMediaId,
                   int photoCount, Instant updatedAt, long version) {}
    record Detail(long id, String title, String description, String visibility, Long coverMediaId,
                  int photoCount, Instant updatedAt, long version, List<Photo> photos) {}
    record Save(String title, String description, String visibility, Long coverMediaId, List<Photo> photos,
                Long version, List<Long> publishPhotoIds) {}

    Response<List<Summary>> publicList();
    Response<Detail> published(long id);
    Response<List<Summary>> ownedList();
    Response<Detail> owned(long id);
    Response<Detail> create(Save input);
    Response<Detail> replace(long id, Save input);
    Response<Void> remove(long id, Long version);
}
