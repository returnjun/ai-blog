package daoha.top.api.dto;

/** 管理员输入的登录凭据，仅用于当前请求。 */
public record AdminLoginRequestDTO(String username, String password) {
    @Override
    public String toString() {
        return "AdminLoginRequestDTO[username=" + username + "]";
    }
}
