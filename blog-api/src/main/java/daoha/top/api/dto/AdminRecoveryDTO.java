package daoha.top.api.dto;

/** 找回邮箱和验证码仅供请求使用。响应只包含脱敏地址，日志不回显凭据。 */
public final class AdminRecoveryDTO {
    private AdminRecoveryDTO() {}

    public record EmailStatus(boolean bound, String maskedEmail) {}

    public record StartBinding(String email, String currentPassword) {
        @Override public String toString() { return "StartBinding[redacted]"; }
    }

    public record ConfirmBinding(String email, String code) {
        @Override public String toString() { return "ConfirmBinding[redacted]"; }
    }

    public record StartReset(String username, String email) {
        @Override public String toString() { return "StartReset[redacted]"; }
    }

    public record ConfirmReset(String username, String email, String code, String newPassword) {
        @Override public String toString() { return "ConfirmReset[redacted]"; }
    }
}
