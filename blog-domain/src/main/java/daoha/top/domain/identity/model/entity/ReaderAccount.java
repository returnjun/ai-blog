package daoha.top.domain.identity.model.entity;

/** 供身份服务校验状态和密码，禁止将此对象直接返回前端。 */
public record ReaderAccount(long id, String email, String nickname, String passwordHash, String status) {
    public boolean active() { return "ACTIVE".equals(status); }
    public ReaderIdentity identity() { return new ReaderIdentity(id, email, nickname); }
}
