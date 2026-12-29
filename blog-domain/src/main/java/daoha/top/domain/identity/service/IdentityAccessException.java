package daoha.top.domain.identity.service;

/** 身份校验与邮件服务错误，入口层转换为对应的 HTTP 状态。 */
public final class IdentityAccessException extends RuntimeException {
    public enum Reason { UNAUTHORIZED, UNAVAILABLE, TOO_MANY }
    private final Reason reason;
    public IdentityAccessException(Reason reason, String message) {
        super(message);
        this.reason = reason;
    }
    public Reason reason() { return reason; }
}
