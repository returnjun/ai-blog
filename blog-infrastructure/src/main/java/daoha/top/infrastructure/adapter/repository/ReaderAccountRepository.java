package daoha.top.infrastructure.adapter.repository;

import daoha.top.domain.identity.adapter.repository.IReaderAccountRepository;
import daoha.top.domain.identity.model.entity.ReaderAccount;
import daoha.top.domain.identity.model.entity.ReaderIdentity;
import daoha.top.domain.identity.model.entity.ManagedReader;
import daoha.top.infrastructure.dao.po.ReaderAccountPO;
import daoha.top.domain.identity.model.valobj.ReaderChallenge;
import daoha.top.infrastructure.dao.IReaderAccountDao;
import org.springframework.stereotype.Repository;

import java.util.Optional;

/** 在基础设施边界将 MyBatis 行对象映射为读者领域模型。 */
@Repository
public class ReaderAccountRepository implements IReaderAccountRepository {
    private final IReaderAccountDao dao;
    public ReaderAccountRepository(IReaderAccountDao dao) { this.dao = dao; }

    public void ensurePending(String email) { dao.ensurePending(email); }
    public Optional<ReaderAccount> lock(String email) {
        return Optional.ofNullable(dao.lock(email)).map(row -> new ReaderAccount(
                row.getId(), row.getEmail(), row.getNickname(), row.getPasswordHash(), row.getStatus()));
    }
    public String challengeHash(long id, ReaderChallenge purpose) {
        return dao.challengeHash(id, purpose.name());
    }
    public void replaceChallenge(long id, ReaderChallenge purpose, String hash) {
        dao.replaceChallenge(id, purpose.name(), hash);
    }
    public boolean consume(long id, ReaderChallenge purpose, String hash) {
        return dao.consume(id, purpose.name(), hash) == 1;
    }
    public void activate(long id, String nickname, String hash) { dao.activate(id, nickname, hash); }
    public void changePassword(long id, String hash) {
        dao.changePassword(id, hash);
        dao.deleteSessions(id);
    }
    public void openSession(long id, String hash) {
        dao.pruneExpired(id);
        dao.insertSession(id, hash);
    }
    public Optional<ReaderIdentity> findSession(String hash) {
        return Optional.ofNullable(dao.findSession(hash))
                .map(row -> new ReaderIdentity(row.getId(), row.getEmail(), row.getNickname()));
    }
    public void revokeSession(String hash) { dao.revokeSession(hash); }
    public Optional<ManagedReader> findVerified(String email) {
        return Optional.ofNullable(dao.findVerified(email)).map(this::managed);
    }

    public Optional<ManagedReader> setVerifiedStatus(long id, String status) {
        ReaderAccountPO reader = dao.lockVerified(id);
        if (reader == null) return Optional.empty();
        if (!status.equals(reader.getStatus())) {
            dao.setStatus(id, status);
            if ("DISABLED".equals(status)) {
                // 拒绝旧会话，同时作废停用前发出的密码重置码。
                dao.deleteSessions(id);
                dao.deleteChallenges(id);
            }
            reader.setStatus(status);
        }
        return Optional.of(managed(reader));
    }

    private ManagedReader managed(ReaderAccountPO row) {
        return new ManagedReader(row.getId(), row.getNickname(), row.getEmail(), row.getStatus());
    }
}
