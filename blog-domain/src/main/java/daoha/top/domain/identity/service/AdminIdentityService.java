package daoha.top.domain.identity.service;

import daoha.top.domain.identity.adapter.port.IPasswordHash;
import daoha.top.domain.identity.adapter.repository.IAdminUserRepository;
import daoha.top.domain.identity.model.entity.AdminCredential;
import daoha.top.domain.identity.model.entity.AdminIdentity;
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

    private String normalize(String username) {
        return username == null ? "" : username.trim().toLowerCase(Locale.ROOT);
    }

    private boolean validPasswordSize(String password) {
        return password != null && !password.isBlank() && password.length() <= 72
                && password.getBytes(StandardCharsets.UTF_8).length <= 72;
    }
}
