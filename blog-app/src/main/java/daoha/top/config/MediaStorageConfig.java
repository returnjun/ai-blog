package daoha.top.config;

import daoha.top.domain.media.adapter.port.IFileStore;
import daoha.top.domain.media.service.factory.FileStoreFactory;
import java.util.List;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** 在应用启动时将部署中已启用的存储适配器交给领域工厂。 */
@Configuration(proxyBeanMethods = false)
public class MediaStorageConfig {
    @Bean
    public FileStoreFactory fileStoreFactory(List<IFileStore> strategies) {
        return new FileStoreFactory(strategies);
    }
}
