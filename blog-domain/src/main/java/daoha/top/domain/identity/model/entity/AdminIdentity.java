package daoha.top.domain.identity.model.entity;

import java.time.LocalDateTime;

/** 已启用的管理员。账号资料变更时间用于撤销变更前签发的会话。 */
public record AdminIdentity(long id, String username, String nickname, LocalDateTime revision) {
}
