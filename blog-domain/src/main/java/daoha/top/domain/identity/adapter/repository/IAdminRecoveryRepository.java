package daoha.top.domain.identity.adapter.repository;

import daoha.top.domain.identity.model.entity.AdminCredential;
import daoha.top.domain.identity.model.entity.AdminIdentity;
import daoha.top.domain.identity.model.valobj.AdminChallenge;

import java.util.Optional;

/** 绑定和找回操作在同一事务内先锁定站主，再读取或更新其邮箱及验证码。 */
public interface IAdminRecoveryRepository {
    Optional<AdminCredential> lockEnabled(String username);
    String verifiedEmail(long id);
    void bind(long id, String email);
    boolean coolingDown(long id, AdminChallenge purpose);
    /** 仅用于重发防重，可返回已过期或尝试次数已耗尽的哈希。 */
    String previousHash(long id, AdminChallenge purpose);
    void replace(AdminIdentity admin, AdminChallenge purpose, String email, String hash);
    /** 仅返回邮箱、账号版本和用途均匹配且仍可验证的哈希。 */
    String activeHash(AdminIdentity admin, AdminChallenge purpose, String email);
    void failedAttempt(long id, AdminChallenge purpose);
    void clear(long id);
}
