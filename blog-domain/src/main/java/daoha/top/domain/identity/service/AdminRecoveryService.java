package daoha.top.domain.identity.service;

import daoha.top.domain.identity.adapter.port.IIdentityMail;
import daoha.top.domain.identity.adapter.port.IPasswordHash;
import daoha.top.domain.identity.adapter.repository.IAdminRecoveryRepository;
import daoha.top.domain.identity.model.entity.AdminCredential;
import daoha.top.domain.identity.model.entity.AdminIdentity;
import daoha.top.domain.identity.model.valobj.AdminChallenge;
import daoha.top.types.exception.SiteException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import static daoha.top.domain.identity.model.valobj.AdminChallenge.BIND;
import static daoha.top.domain.identity.model.valobj.AdminChallenge.RESET;

/** 在站主行锁内串行签发、换绑和重置。验证码的授权范围包括用途、收件地址和签发时的账号版本。 */
@Service
public class AdminRecoveryService {
    private final AdminIdentityService identities;
    private final IAdminRecoveryRepository recovery;
    private final IPasswordHash passwords;
    private final IIdentityMail mail;

    public AdminRecoveryService(AdminIdentityService identities, IAdminRecoveryRepository recovery,
                                IPasswordHash passwords, IIdentityMail mail) {
        this.identities = identities;
        this.recovery = recovery;
        this.passwords = passwords;
        this.mail = mail;
    }

    public String maskedEmail(AdminIdentity owner) {
        String email = recovery.verifiedEmail(owner.id());
        if (email == null) return null;
        int at = email.indexOf('@');
        return (at > 1 ? email.substring(0, 1) : "") + "***" + email.substring(at);
    }

    @Transactional
    public void requestBinding(AdminIdentity owner, String address, String currentPassword) {
        String email = EmailVerification.normalize(address);
        AdminCredential credential = lockOwner(owner);
        identities.verifyCurrentPassword(credential, currentPassword);
        if (recovery.coolingDown(owner.id(), BIND)) {
            throw new IdentityAccessException(IdentityAccessException.Reason.TOO_MANY, "请在上次发码 60 秒后重试");
        }
        issue(owner, BIND, email);
    }

    @Transactional
    public boolean bind(AdminIdentity owner, String address, String code) {
        String email = EmailVerification.normalize(address);
        lockOwner(owner);
        if (!verify(owner, BIND, email, code)) return false;
        // 换绑成功之前原邮箱始终有效。提交绑定时一并作废旧邮箱上的找回码。
        recovery.bind(owner.id(), email);
        return true;
    }

    @Transactional
    public void requestReset(String username, String address) {
        String email = EmailVerification.normalize(address);
        AdminCredential credential = lockForReset(username, email);
        if (credential == null || recovery.coolingDown(credential.identity().id(), RESET)) return;
        issue(credential.identity(), RESET, email);
    }

    @Transactional
    public boolean reset(String username, String address, String code, String newPassword) {
        String email = EmailVerification.normalize(address);
        AdminCredential credential = lockForReset(username, email);
        if (credential == null || !verify(credential.identity(), RESET, email, code)) return false;
        identities.replacePassword(credential, newPassword);
        recovery.clear(credential.identity().id());
        return true;
    }

    private AdminCredential lockOwner(AdminIdentity owner) {
        return recovery.lockEnabled(owner.username())
                .filter(account -> owner.equals(account.identity()))
                .orElseThrow(() -> SiteException.conflict("账号信息已变化，请重新登录"));
    }

    private AdminCredential lockForReset(String username, String email) {
        String login = AdminIdentityService.normalize(username);
        if (login.isEmpty() || login.length() > 50) throw SiteException.invalid("请输入写作台账号");
        return recovery.lockEnabled(login)
                .filter(account -> email.equals(recovery.verifiedEmail(account.identity().id())))
                .orElse(null);
    }

    private void issue(AdminIdentity owner, AdminChallenge purpose, String email) {
        String code = EmailVerification.generate(passwords, recovery.previousHash(owner.id(), purpose));
        recovery.replace(owner, purpose, email, passwords.encode(code));
        // SMTP 提交异常使本次替换回滚，避免发送失败却把上封邮件作废。
        mail.deliver(email, purpose, code);
    }

    private boolean verify(AdminIdentity owner, AdminChallenge purpose, String email, String code) {
        String hash = recovery.activeHash(owner, purpose, email);
        if (hash == null) return false;
        if (EmailVerification.matches(passwords, code, hash)) return true;
        recovery.failedAttempt(owner.id(), purpose);
        // 返回失败结果，在事务提交后由 HTTP 层生成 400，避免异常回滚错误次数。
        return false;
    }
}
