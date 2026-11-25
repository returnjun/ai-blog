package daoha.top.api;

import daoha.top.api.dto.PageDTO;
import daoha.top.api.response.Response;
import java.io.InputStream;

/** 媒体管理契约。文件内容与元数据分开传输。 */
public interface IMediaService {
    record Media(long id,String name,String mime,long size,String visibility,String status) {}
    record Access(String visibility) {}
    record FileContent(String name,String mime,long size,InputStream input) {}
    Response<Media> upload(String name, InputStream data);
    Response<PageDTO<Media>> list(int page, int size);
    Response<Media> setVisibility(long id, Access input);
    Response<Void> remove(long id);
    FileContent open(long id);
}
