package daoha.top.domain.identity.service;

import daoha.top.domain.identity.adapter.port.IPasswordHash;
import daoha.top.domain.identity.adapter.port.IIdentityMail;
import daoha.top.domain.identity.adapter.repository.IReaderAccountRepository;
import daoha.top.domain.identity.model.entity.ReaderAccount;
import daoha.top.domain.identity.model.entity.ReaderIdentity;
import daoha.top.domain.identity.model.entity.ManagedReader;
import daoha.top.domain.identity.model.valobj.ReaderChallenge;
import daoha.top.types.exception.SiteException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Optional;
import java.util.regex.Pattern;

/** 管理读者从邮箱验证到登录、重设密码的生命周期，所有令牌仅持久化摘要。 */
@Service
public class ReaderIdentityService {
    private static final Pattern TOKEN = Pattern.compile("[A-Za-z0-9_-]{43}");
    private static final SecureRandom RANDOM = new SecureRandom();
    private final IReaderAccountRepository readers;
    private final IPasswordHash passwords;
    private final IIdentityMail mail;
    private final String missingHash;

    public ReaderIdentityService(IReaderAccountRepository readers, IPasswordHash passwords, IIdentityMail mail) {
        this.readers = readers;
        this.passwords = passwords;
        this.mail = mail;
        this.missingHash = passwords.encode(secret(32));
    }

    @Transactional
    public void issue(String address, ReaderChallenge purpose) {
        String email = EmailVerification.normalize(address);
        if (purpose == ReaderChallenge.VERIFY) readers.ensurePending(email);
        Optional<ReaderAccount> account = readers.lock(email);
        if (account.isEmpty() || !eligible(account.get(), purpose)) return;
        long id = account.get().id();
        String code = EmailVerification.generate(passwords, readers.challengeHash(id, purpose));
        readers.replaceChallenge(id, purpose, passwords.encode(code));
        // 投递失败时回滚替换操作，先前尚未过期的验证码仍可使用。
        mail.deliver(email, purpose, code);
    }

    @Transactional
    public void verify(String email, String code, String nickname, String password) {
        String displayName = nickname == null ? "" : nickname.strip();
        if (displayName.isEmpty() || displayName.codePointCount(0, displayName.length()) > 50
                || displayName.codePoints().anyMatch(Character::isISOControl)) {
            throw SiteException.invalid("昵称须为 1 至 50 个可显示字符");
        }
        validatePassword(password);
        ReaderAccount account = redeem(email, code, ReaderChallenge.VERIFY);
        readers.activate(account.id(), displayName, passwords.encode(password));
    }

    @Transactional
    public void reset(String email, String code, String password) {
        validatePassword(password);
        ReaderAccount account = redeem(email, code, ReaderChallenge.RESET);
        readers.changePassword(account.id(), passwords.encode(password));
    }

    /** 与重置密码串行，使重置前签发的会话全部失效。 */
    @Transactional
    public Login login(String email, String password, String previousToken) {
        Optional<ReaderAccount> account = readers.lock(EmailVerification.normalize(email)).filter(ReaderAccount::active);
        if (password == null || password.isBlank() || password.getBytes(StandardCharsets.UTF_8).length > 72
                || !passwords.matches(password, account.map(ReaderAccount::passwordHash).orElse(missingHash))
                || account.isEmpty()) {
            throw new IdentityAccessException(IdentityAccessException.Reason.UNAUTHORIZED, "邮箱或密码无效");
        }
        logout(previousToken);
        String token = secret(32);
        readers.openSession(account.get().id(), digest(token));
        return new Login(account.get().identity(), token);
    }

    public Optional<ReaderIdentity> current(String token) {
        if (token == null || !TOKEN.matcher(token).matches()) return Optional.empty();
        return readers.findSession(digest(token));
    }

    public void logout(String token) {
        if (token != null && TOKEN.matcher(token).matches()) readers.revokeSession(digest(token));
    }

    public record Login(ReaderIdentity identity, String token) {}

    public ManagedReader findVerified(String email) {
        return readers.findVerified(EmailVerification.normalize(email)).orElseThrow(() -> SiteException.notFound("未找到已验证读者"));
    }

    /** 只有完成邮箱验证的读者才可被停用或恢复。 */
    @Transactional
    public ManagedReader updateVerifiedStatus(long id, String status) {
        if (!"ACTIVE".equals(status) && !"DISABLED".equals(status)) {
            throw SiteException.invalid("读者状态必须为 ACTIVE 或 DISABLED");
        }
        return readers.setVerifiedStatus(id, status).orElseThrow(() -> SiteException.notFound("未找到已验证读者"));
    }

    private ReaderAccount redeem(String email, String code, ReaderChallenge purpose) {
        ReaderAccount account = readers.lock(EmailVerification.normalize(email)).filter(value -> eligible(value, purpose)).orElse(null);
        String hash = account == null ? null : readers.challengeHash(account.id(), purpose);
        if (account == null || !EmailVerification.matches(passwords, code, hash)
                || !readers.consume(account.id(), purpose, hash)) {
            throw SiteException.invalid("验证码无效或已过期");
        }
        return account;
    }

    private boolean eligible(ReaderAccount account, ReaderChallenge purpose) {
        return purpose == ReaderChallenge.VERIFY ? "PENDING".equals(account.status()) : account.active();
    }

    private void validatePassword(String password) {
        if (password == null || password.isBlank() || password.codePointCount(0, password.length()) < 8
                || password.getBytes(StandardCharsets.UTF_8).length > 72) {
            throw SiteException.invalid("密码至少 8 个字符，UTF-8 长度最多 72 字节");
        }
    }

    private static String secret(int bytes) {
        byte[] random = new byte[bytes];
        RANDOM.nextBytes(random);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(random);
    }

    private static String digest(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }
}
