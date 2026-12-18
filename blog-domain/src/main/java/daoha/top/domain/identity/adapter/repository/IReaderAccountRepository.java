package daoha.top.domain.identity.adapter.repository;

import daoha.top.domain.identity.model.entity.ReaderAccount;
import daoha.top.domain.identity.model.entity.ReaderIdentity;
import daoha.top.domain.identity.model.entity.ManagedReader;
import daoha.top.domain.identity.model.valobj.ReaderChallenge;

import java.util.Optional;

/** 持久化读者、一次性凭据与独立会话。所有竞争写入均先锁定读者行。 */
public interface IReaderAccountRepository {
    void ensurePending(String email);
    Optional<ReaderAccount> lock(String email);
    String challengeHash(long readerId, ReaderChallenge purpose);
    void replaceChallenge(long readerId, ReaderChallenge purpose, String hash);
    boolean consume(long readerId, ReaderChallenge purpose, String hash);
    void activate(long readerId, String nickname, String passwordHash);
    void changePassword(long readerId, String passwordHash);
    void openSession(long readerId, String tokenHash);
    Optional<ReaderIdentity> findSession(String tokenHash);
    void revokeSession(String tokenHash);
    Optional<ManagedReader> findVerified(String email);
    Optional<ManagedReader> setVerifiedStatus(long id, String status);
}
