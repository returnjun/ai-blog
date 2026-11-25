package daoha.top.domain.media.adapter.port;

import java.io.InputStream;

/** 本地存储端口，调用者使用相对对象键。 */
public interface IFileStore {
    long writeNew(String key, InputStream input);
    InputStream open(String key);
    void delete(String key);
}
