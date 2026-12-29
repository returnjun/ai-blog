package daoha.top.domain.identity.service;

import daoha.top.domain.identity.adapter.port.IPasswordHash;
import daoha.top.domain.identity.adapter.repository.IAdminUserRepository;
import daoha.top.domain.identity.model.entity.AdminCredential;
import daoha.top.domain.identity.model.entity.AdminIdentity;
import daoha.top.types.exception.SiteException;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

/** 登录只接受启用账号。校验未知用户名也执行同一密码比对操作。 */
@Service
public class AdminIdentityService {
    private final IAdminUserRepository accounts;
    private final IPasswordHash passwords;
    private final String missingUserHash;

    public AdminIdentityService(IAdminUserRepository accounts, IPasswordHash passwords) {
        this.accounts = accounts;
        this.passwords = passwords;
        this.missingUserHash = passwords.encode(UUID.randomUUID().toString());
    }

    public Optional<AdminIdentity> authenticate(String username, String password) {
        String loginName = normalize(username);
        if (loginName.isEmpty() || loginName.length() > 50 || !validPasswordSize(password)) {
            return Optional.empty();
        }
        Optional<AdminCredential> account = accounts.findLoginCredential(loginName);
        boolean accepted = passwords.matches(password, account.map(AdminCredential::hash).orElse(missingUserHash));
        return accepted ? account.map(AdminCredential::identity) : Optional.empty();
    }

    public Optional<AdminIdentity> findEnabled(long id) {
        return accounts.findEnabled(id);
    }

    /** 哈希计算期间不持有数据库锁。写入时复核会话版本与旧哈希，防止并发覆盖。 */
    public void changePassword(AdminIdentity current, String currentPassword, String newPassword) {
        AdminCredential credential = accounts.findLoginCredential(current.username())
                .filter(account -> current.equals(account.identity()))
                .orElseThrow(() -> SiteException.conflict("账号信息已变化，请重新登录"));
        verifyCurrentPassword(credential, currentPassword);
        replacePassword(credential, newPassword);
    }

    void verifyCurrentPassword(AdminCredential credential, String currentPassword) {
        if (!validPasswordSize(currentPassword) || !passwords.matches(currentPassword, credential.hash())) {
            throw SiteException.invalid("当前密码不正确");
        }
    }

    /** 仅由同一身份域内已验证当前密码或邮箱验证码的流程调用。 */
    void replacePassword(AdminCredential credential, String newPassword) {
        if (!validPasswordSize(newPassword) || newPassword.codePointCount(0, newPassword.length()) < 12
                || !StandardCharsets.UTF_8.newEncoder().canEncode(newPassword)
                || newPassword.indexOf('\r') >= 0 || newPassword.indexOf('\n') >= 0) {
            throw SiteException.invalid("新密码至少 12 个字符，UTF-8 不超过 72 字节，不能全为空白或含换行");
        }
        if (passwords.matches(newPassword, credential.hash())) {
            throw SiteException.invalid("新密码不能与当前密码相同");
        }
        if (!accounts.changePassword(credential, passwords.encode(newPassword))) {
            throw SiteException.conflict("账号信息已变化，请重新登录");
        }
    }

    /** 仅在配置了初始化凭据且账号表为空时建号，任何既有账号均保留原有资料。 */
    public boolean initializeIfEmpty(String username, String password) {
        String loginName = normalize(username);
        if (loginName.isEmpty() || loginName.length() > 50) {
            throw new IllegalArgumentException("初始管理员登录名须为 1 至 50 个字符");
        }
        if (!validPasswordSize(password) || password.length() < 12) {
            throw new IllegalArgumentException("初始管理员密码至少 12 个字符且 UTF-8 不超过 72 字节");
        }
        return accounts.initializeIfEmpty(loginName, passwords.encode(password));
    }

    static String normalize(String username) {
        return username == null ? "" : username.trim().toLowerCase(Locale.ROOT);
    }

    private boolean validPasswordSize(String password) {
        return password != null && !password.isBlank() && password.length() <= 72
                && password.getBytes(StandardCharsets.UTF_8).length <= 72;
    }
}
