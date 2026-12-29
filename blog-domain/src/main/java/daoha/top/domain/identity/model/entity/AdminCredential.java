package daoha.top.domain.identity.model.entity;

/** 仅用于站主身份校验的凭据，日志与对外响应均不暴露密码哈希。 */
public record AdminCredential(AdminIdentity identity, String hash) {
    @Override
    public String toString() {
        return "AdminCredential[id=" + identity.id() + "]";
    }
}
