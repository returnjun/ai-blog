package daoha.top.domain.settings.service;

import daoha.top.domain.activity.service.StudioActivityService;
import daoha.top.domain.media.service.factory.FileStoreFactory;
import daoha.top.domain.settings.adapter.repository.ISiteSettingRepository;
import daoha.top.types.exception.SiteException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigInteger;
import java.time.DateTimeException;
import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/** 站点显示参数和上传默认配置；公开读取使用展示键的明确名单。 */
@Service
public class SiteSettingsService {
    private static final Set<String> DISPLAY_KEYS = Set.of("site_name", "site_description", "site_timezone", "page_size");
    private static final Set<String> ADMIN_KEYS = Set.of("site_name", "site_description", "site_timezone", "page_size", "media_default_storage");
    private final ISiteSettingRepository repository;
    private final FileStoreFactory fileStores;
    private final StudioActivityService activity;

    public SiteSettingsService(ISiteSettingRepository repository, FileStoreFactory fileStores,
                               StudioActivityService activity) {
        this.repository = repository;
        this.fileStores = fileStores;
        this.activity = activity;
    }

    /** 管理端的可选存储方式与上传服务共用同一组已启用策略。 */
    public Map<String, String> storageProviders() { return fileStores.enabledProviders(); }

    public Map<String, Object> publicSettings() { return select(DISPLAY_KEYS); }

    public Map<String, Object> adminSettings() { return select(ADMIN_KEYS); }

    private Map<String, Object> select(Set<String> keys) {
        Map<String, Object> result = new LinkedHashMap<>();
        repository.readAll().forEach((key, value) -> {
            if (keys.contains(key)) result.put(key, value);
        });
        return result;
    }

    /** 改动一个键，其他管理员对不同配置项的改动同时保留。 */
    @Transactional
    public Map<String, Object> update(long owner, String key, Object value) {
        Object normalized = switch (key) {
            case "site_name" -> text(value, false);
            case "site_description" -> text(value, true);
            case "site_timezone" -> timezone(value);
            case "page_size" -> pageSize(value);
            case "media_default_storage" -> {
                if (!(value instanceof String provider) || !fileStores.isEnabled(provider)) {
                    throw SiteException.invalid("请选择已启用的上传存储方式");
                }
                yield provider;
            }
            default -> throw SiteException.invalid("未知的站点配置键");
        };
        var current = adminSettings();
        if (!normalized.equals(current.get(key))) {
            repository.put(key, normalized);
            activity.record(owner, "SETTING_EDIT", null);
            current.put(key, normalized);
        }
        return current;
    }

    private static String text(Object value, boolean allowEmpty) {
        if (!(value instanceof String s) || (!allowEmpty && s.isBlank())) throw SiteException.invalid("请输入有效的文本值");
        return s.strip();
    }

    private static String timezone(Object value) {
        String zone = text(value, false);
        try {
            return ZoneId.of(zone).getId();
        } catch (DateTimeException ex) {
            throw SiteException.invalid("无法识别该时区");
        }
    }

    private static int pageSize(Object value) {
        if (!(value instanceof Integer || value instanceof Long || value instanceof BigInteger)) {
            throw SiteException.invalid("每页条数应为 1 到 100 的整数");
        }
        BigInteger size = new BigInteger(value.toString());
        if (size.signum() < 1 || size.compareTo(BigInteger.valueOf(100)) > 0) {
            throw SiteException.invalid("每页条数应为 1 到 100 的整数");
        }
        return size.intValueExact();
    }
}
