package daoha.top.domain.settings.adapter.repository;

import java.util.Map;

/** 站点设置以原生值在业务层流转，持久化层负责 JSON 编解码。 */
public interface ISiteSettingRepository {
    Map<String, Object> readAll();
    void put(String key, Object value);
}
