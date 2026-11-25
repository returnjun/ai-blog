package daoha.top.test.dao;

import daoha.top.infrastructure.dao.IAdminUserDao;
import daoha.top.infrastructure.dao.po.AdminUserPO;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

/**
 * 使用应用的 Spring 数据源、MyBatis 配置和真实 MySQL。通过 SPRING_DATASOURCE_URL
 * 指向已初始化的独立测试库，PERSONAL_SITE_DB_PASSWORD 提供密码；每个用例结束后回滚。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
@Transactional
abstract class MapperIntegrationSupport {

    @Autowired
    private ApplicationContext context;
    @Autowired
    private JdbcTemplate jdbc;
    private long ownerId;
    private long otherOwnerId;

    @BeforeEach
    void createTestOwners() {
        ownerId = createOwner();
        otherOwnerId = createOwner();
    }

    private long createOwner() {
        AdminUserPO user = new AdminUserPO();
        user.setUsername("it-" + UUID.randomUUID());
        user.setPasswordHash(jdbc.queryForObject("SELECT SHA2(UUID(), 256)", String.class));
        mapper(IAdminUserDao.class).insert(user);
        return user.getId();
    }

    protected <T> T mapper(Class<T> type) {
        return context.getBean(type);
    }

    protected JdbcTemplate jdbc() {
        return jdbc;
    }

    protected long ownerId() {
        return ownerId;
    }

    protected long otherOwnerId() {
        return otherOwnerId;
    }
}
