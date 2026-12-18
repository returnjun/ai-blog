package daoha.top.trigger.http;

import daoha.top.api.ISiteSettingsService;
import daoha.top.api.dto.SettingValueDTO;
import daoha.top.api.response.Response;
import daoha.top.domain.settings.service.SiteSettingsService;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/** 公开站点展示配置，管理入口由统一的管理员会话拦截器鉴权。 */
@RestController
public class SiteSettingsController implements ISiteSettingsService {
    private final SiteSettingsService settings;
    private final AdminSession session;

    public SiteSettingsController(SiteSettingsService settings, AdminSession session) {
        this.settings = settings;
        this.session = session;
    }

    @Override
    @GetMapping("/api/v1/settings")
    public Response<Map<String, Object>> publicSettings() {
        return new Response<>("0000", "成功", settings.publicSettings());
    }

    @Override
    @GetMapping("/api/v1/admin/settings")
    public Response<Map<String, Object>> adminSettings() {
        return new Response<>("0000", "成功", settings.adminSettings());
    }

    @Override
    @GetMapping("/api/v1/admin/settings/storage-providers")
    public Response<Map<String, String>> storageProviders() {
        return new Response<>("0000", "成功", settings.storageProviders());
    }

    @Override
    @PutMapping("/api/v1/admin/settings/{key}")
    public Response<Map<String, Object>> update(@PathVariable("key") String key, @RequestBody SettingValueDTO request) {
        return new Response<>("0000", "成功", settings.update(session.currentId(), key, request.value()));
    }
}
