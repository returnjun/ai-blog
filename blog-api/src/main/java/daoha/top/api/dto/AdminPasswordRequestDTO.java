package daoha.top.api.dto;

/** 修改当前站主密码。账号来自服务端会话，凭据不进入日志或响应。 */
public record AdminPasswordRequestDTO(String currentPassword, String newPassword) {
    @Override
    public String toString() {
        return "AdminPasswordRequestDTO[redacted]";
    }
}
