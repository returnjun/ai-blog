package daoha.top.infrastructure.adapter.repository;

import daoha.top.domain.identity.adapter.repository.IAdminRecoveryRepository;
import daoha.top.domain.identity.model.entity.AdminCredential;
import daoha.top.domain.identity.model.entity.AdminIdentity;
import daoha.top.domain.identity.model.valobj.AdminChallenge;
import daoha.top.infrastructure.dao.IAdminRecoveryDao;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public class AdminRecoveryRepository implements IAdminRecoveryRepository {
    private final IAdminRecoveryDao dao;

    public AdminRecoveryRepository(IAdminRecoveryDao dao) {
        this.dao = dao;
    }

    @Override
    public Optional<AdminCredential> lockEnabled(String username) {
        return Optional.ofNullable(dao.lockEnabled(username)).map(row -> new AdminCredential(
                new AdminIdentity(row.getId(), row.getUsername(), row.getNickname(), row.getUpdatedAt()),
                row.getPasswordHash()));
    }

    @Override
    public String verifiedEmail(long id) {
        return dao.verifiedEmail(id);
    }

    @Override
    public void bind(long id, String email) {
        dao.bind(id, email);
        // 换绑完成的同时作废旧邮箱的重置码及本次绑定码。
        dao.clear(id);
    }

    @Override
    public boolean coolingDown(long id, AdminChallenge purpose) {
        return dao.coolingDown(id, purpose.name());
    }

    @Override
    public String previousHash(long id, AdminChallenge purpose) {
        return dao.previousHash(id, purpose.name());
    }

    @Override
    public void replace(AdminIdentity admin, AdminChallenge purpose, String email, String hash) {
        dao.replace(admin.id(), admin.revision(), purpose.name(), email, hash);
    }

    @Override
    public String activeHash(AdminIdentity admin, AdminChallenge purpose, String email) {
        return dao.activeHash(admin.id(), admin.revision(), purpose.name(), email);
    }

    @Override
    public void failedAttempt(long id, AdminChallenge purpose) {
        dao.failedAttempt(id, purpose.name());
    }

    @Override
    public void clear(long id) {
        dao.clear(id);
    }
}
