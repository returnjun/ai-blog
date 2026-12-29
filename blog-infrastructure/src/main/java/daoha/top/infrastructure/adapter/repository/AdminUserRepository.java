package daoha.top.infrastructure.adapter.repository;

import daoha.top.domain.identity.adapter.repository.IAdminUserRepository;
import daoha.top.domain.identity.model.entity.AdminCredential;
import daoha.top.domain.identity.model.entity.AdminIdentity;
import daoha.top.infrastructure.dao.IAdminUserDao;
import daoha.top.infrastructure.dao.po.AdminUserPO;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.session.SqlSessionFactory;
import org.springframework.stereotype.Repository;

import java.util.Optional;

/** 将登录凭据及启用状态读自管理员表。初始化过程在同一数据库连接上串行执行。 */
@Repository
public class AdminUserRepository implements IAdminUserRepository {
    private final IAdminUserDao admins;
    private final SqlSessionFactory sessions;

    public AdminUserRepository(IAdminUserDao admins, SqlSessionFactory sessions) {
        this.admins = admins;
        this.sessions = sessions;
    }

    @Override
    public Optional<AdminCredential> findLoginCredential(String username) {
        return Optional.ofNullable(admins.findEnabledByUsername(username))
                .map(row -> new AdminCredential(identity(row), row.getPasswordHash()));
    }

    @Override
    public Optional<AdminIdentity> findEnabled(long id) {
        return Optional.ofNullable(admins.findById(id))
                .filter(row -> "ENABLED".equals(row.getStatus())).map(this::identity);
    }

    @Override
    public boolean changePassword(AdminCredential expected, String newHash) {
        AdminIdentity account = expected.identity();
        return admins.changePassword(account.id(), account.revision(), expected.hash(), newHash) == 1;
    }

    @Override
    public boolean initializeIfEmpty(String username, String hash) {
        // MySQL 命名锁属于连接，需在同一个自动提交会话中获取、检查、插入并释放。
        try (SqlSession session = sessions.openSession(true)) {
            IAdminUserDao bootstrap = session.getMapper(IAdminUserDao.class);
            if (!Boolean.TRUE.equals(bootstrap.acquireInitializationLock())) {
                throw new IllegalStateException("获取首个管理员的初始化锁超时");
            }
            try {
                if (!bootstrap.list(null, 0, 1).isEmpty()) {
                    return false;
                }
                AdminUserPO admin = new AdminUserPO();
                admin.setUsername(username);
                admin.setPasswordHash(hash);
                admin.setNickname(username);
                bootstrap.insert(admin);
                session.commit();
                return true;
            } finally {
                bootstrap.releaseInitializationLock();
            }
        }
    }

    private AdminIdentity identity(AdminUserPO row) {
        return new AdminIdentity(row.getId(), row.getUsername(), row.getNickname(), row.getUpdatedAt());
    }
}
