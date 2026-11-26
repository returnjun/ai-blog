package daoha.top.domain.media.service.factory;

import daoha.top.domain.media.adapter.port.IFileStore;
import daoha.top.domain.media.model.valobj.StorageLocation;
import daoha.top.types.exception.SiteException;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** 以实际启用的存储策略为准，统一选择文件适配器和管理端可选项。 */
public final class FileStoreFactory {
    private final Map<String, IFileStore> stores;
    private final Map<String, String> providers;

    public FileStoreFactory(List<IFileStore> strategies) {
        Map<String, IFileStore> byCode = new HashMap<>();
        Map<String, String> labels = new TreeMap<>();
        for (IFileStore strategy : strategies) {
            String code = strategy.provider();
            String label = strategy.displayName();
            if (code == null || code.isBlank() || label == null || label.isBlank()) {
                throw new IllegalStateException("文件存储策略必须声明存储代码和展示名称");
            }
            if (byCode.putIfAbsent(code, strategy) != null) {
                throw new IllegalStateException("重复的文件存储策略：" + code);
            }
            labels.put(code, label);
        }
        stores = Collections.unmodifiableMap(byCode);
        providers = Collections.unmodifiableMap(labels);
    }

    /** 只列出已装配的适配器，按存储代码排序。 */
    public Map<String, String> enabledProviders() {
        return providers;
    }

    public boolean isEnabled(String provider) {
        return stores.containsKey(provider);
    }

    public IFileStore forProvider(String provider) {
        IFileStore store = stores.get(provider);
        if (store == null) throw SiteException.conflict("此存储方式尚未配置：" + provider);
        return store;
    }

    /** 在预留数据库记录前核对适配器生成的位置，避免把文件路由到其他存储。 */
    public StorageLocation newLocation(String provider) {
        StorageLocation location = forProvider(provider).newLocation();
        if (location == null || !provider.equals(location.provider())) {
            throw new IllegalStateException("分配的媒体位置与存储策略不匹配：" + provider);
        }
        return location;
    }
}
