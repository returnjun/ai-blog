package daoha.top.api;

import daoha.top.api.dto.AdminLoginRequestDTO;
import daoha.top.api.dto.AdminPasswordRequestDTO;
import daoha.top.api.dto.AdminProfileDTO;
import daoha.top.api.response.Response;

/** 后台登录、当前身份、修改密码和登出契约。 */
public interface IAdminSessionService {
    Response<AdminProfileDTO> login(AdminLoginRequestDTO request);
    Response<AdminProfileDTO> current();
    Response<Void> changePassword(AdminPasswordRequestDTO request);
    Response<Void> logout();
}
