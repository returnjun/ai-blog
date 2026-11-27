package daoha.top.domain.identity.model.entity;

/** 站主可见的已验证读者资料，查询状态无需载入密码凭据。 */
public record ManagedReader(long id, String nickname, String email, String status) {}
