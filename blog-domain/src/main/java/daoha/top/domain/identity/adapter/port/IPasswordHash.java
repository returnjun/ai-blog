package daoha.top.domain.identity.adapter.port;

/** 用于管理员密码的慢哈希，具体算法及随机盐由适配器负责。 */
public interface IPasswordHash {
    String encode(String password);
    boolean matches(String password, String hash);
}
