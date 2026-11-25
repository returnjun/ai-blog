package daoha.top.api;

import daoha.top.api.dto.SettingValueDTO;
import daoha.top.api.response.Response;

import java.util.Map;

/** 访客站点参数与管理员站点设置的访问契约。 */
public interface ISiteSettingsService {
    Response<Map<String, Object>> publicSettings();
    Response<Map<String, Object>> adminSettings();
    Response<Map<String, Object>> update(String key, SettingValueDTO request);
}
