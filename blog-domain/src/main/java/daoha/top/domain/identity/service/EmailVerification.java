package daoha.top.domain.identity.service;

import daoha.top.domain.identity.adapter.port.IPasswordHash;
import daoha.top.types.exception.SiteException;

import java.security.SecureRandom;
import java.util.Locale;
import java.util.regex.Pattern;

/** 读者和站主共用地址校验与短码格式。签发、存储和消费由各自的身份流程负责。 */
final class EmailVerification {
    private static final SecureRandom RANDOM = new SecureRandom();
    private EmailVerification() {}

    // 使用常见 ASCII 邮箱形式，支持分段和加号别名，域名每段最多 63 字符。
    private static final String EMAIL_ATOM = "[a-z0-9!#$%&'*+/=?^_`{|}~-]+";
    private static final String DOMAIN_LABEL = "[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?";
    private static final Pattern EMAIL = Pattern.compile(EMAIL_ATOM + "(?:\\." + EMAIL_ATOM + ")*@"
            + DOMAIN_LABEL + "(?:\\." + DOMAIN_LABEL + ")+");
    private static final Pattern CODE = Pattern.compile("[0-9]{6}");

    static String normalize(String address) {
        String email = address == null ? "" : address.strip().toLowerCase(Locale.ROOT);
        if (email.length() > 254 || email.indexOf('@') > 64 || !EMAIL.matcher(email).matches()) {
            throw SiteException.invalid("请输入有效邮箱");
        }
        return email;
    }

    static String generate(IPasswordHash passwords, String previousHash) {
        String code;
        do {
            code = String.format(Locale.ROOT, "%06d", RANDOM.nextInt(1_000_000));
        } while (previousHash != null && passwords.matches(code, previousHash));
        return code;
    }

    static boolean matches(IPasswordHash passwords, String code, String hash) {
        return hash != null && code != null && CODE.matcher(code).matches() && passwords.matches(code, hash);
    }
}
