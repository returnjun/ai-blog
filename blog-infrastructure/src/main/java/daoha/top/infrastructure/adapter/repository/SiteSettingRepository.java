package daoha.top.infrastructure.adapter.repository;

import com.alibaba.fastjson.JSON;
import daoha.top.domain.settings.adapter.repository.ISiteSettingRepository;
import daoha.top.infrastructure.dao.ISiteSettingDao;
import daoha.top.infrastructure.dao.po.SiteSettingPO;
import org.springframework.stereotype.Repository;

import java.util.LinkedHashMap;
import java.util.Map;

/** 将持久化的 JSON 值还原为原生标量，写入时按原类型编码。 */
@Repository
public class SiteSettingRepository implements ISiteSettingRepository {
    private final ISiteSettingDao dao;
    public SiteSettingRepository(ISiteSettingDao dao) { this.dao = dao; }

    @Override
    public Map<String, Object> readAll() {
        Map<String, Object> values = new LinkedHashMap<>();
        for (SiteSettingPO row : dao.listAll()) {
            values.put(row.getSettingKey(), JSON.parse(row.getSettingValue()));
        }
        return values;
    }

    @Override
    public void put(String key, Object value) {
        SiteSettingPO row = new SiteSettingPO();
        row.setSettingKey(key);
        row.setSettingValue(JSON.toJSONString(value));
        dao.upsert(row);
    }
}
