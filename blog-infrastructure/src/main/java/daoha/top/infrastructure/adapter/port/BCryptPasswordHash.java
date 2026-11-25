package daoha.top.infrastructure.adapter.port;

import daoha.top.domain.identity.adapter.port.IPasswordHash;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Component;

/** 为每个管理员密码生成独立随机盐并使用 BCrypt 比对。 */
@Component
public class BCryptPasswordHash implements IPasswordHash {
    private final BCryptPasswordEncoder encoder = new BCryptPasswordEncoder(12);

    @Override
    public String encode(String password) {
        return encoder.encode(password);
    }

    @Override
    public boolean matches(String password, String hash) {
        return encoder.matches(password, hash);
    }
}
