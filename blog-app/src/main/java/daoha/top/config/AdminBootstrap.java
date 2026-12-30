package daoha.top.config;

import daoha.top.domain.identity.service.AdminIdentityService;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.env.Environment;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.stereotype.Component;

import javax.sql.DataSource;

/** 部署者显式配置两项环境变量时初始化首个管理员，后续启动保留原账号。 */
@Component
public class AdminBootstrap implements ApplicationRunner {
    private final Environment environment;
    private final AdminIdentityService identities;
    private final DataSource dataSource;

    public AdminBootstrap(Environment environment, AdminIdentityService identities, DataSource dataSource) {
        this.environment = environment;
        this.identities = identities;
        this.dataSource = dataSource;
    }

    @Override
    public void run(ApplicationArguments args) {
        String username = environment.getProperty("PERSONAL_SITE_ADMIN_USERNAME");
        String password = environment.getProperty("PERSONAL_SITE_ADMIN_PASSWORD");
        if ((username != null || password != null) && identities.initializeIfEmpty(username, password)) {
            // 仅首次建号时导入，站主改名、改入口或回收后，启动服务不再覆盖。
            var tools = new ResourceDatabasePopulator(new ClassPathResource("bootstrap/35_pocket_tools.sql"));
            tools.setSqlScriptEncoding("UTF-8");
            tools.execute(dataSource);
        }
    }
}
