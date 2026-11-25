package daoha.top.config;

import daoha.top.domain.identity.service.AdminIdentityService;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

/** 部署者显式配置两项环境变量时初始化首个管理员，后续启动保留原账号。 */
@Component
public class AdminBootstrap implements ApplicationRunner {
    private final Environment environment;
    private final AdminIdentityService identities;

    public AdminBootstrap(Environment environment, AdminIdentityService identities) {
        this.environment = environment;
        this.identities = identities;
    }

    @Override
    public void run(ApplicationArguments args) {
        String username = environment.getProperty("PERSONAL_SITE_ADMIN_USERNAME");
        String password = environment.getProperty("PERSONAL_SITE_ADMIN_PASSWORD");
        if (username != null || password != null) {
            identities.initializeIfEmpty(username, password);
        }
    }
}
