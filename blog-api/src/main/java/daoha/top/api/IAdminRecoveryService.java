package daoha.top.api;

import daoha.top.api.dto.AdminRecoveryDTO;
import daoha.top.api.response.Response;

/** 已登录站主管理找回邮箱，忘记密码时通过已验证邮箱重设密码。 */
public interface IAdminRecoveryService {
    Response<AdminRecoveryDTO.EmailStatus> emailStatus();
    Response<Void> requestBinding(AdminRecoveryDTO.StartBinding data);
    Response<AdminRecoveryDTO.EmailStatus> bind(AdminRecoveryDTO.ConfirmBinding data);
    Response<Void> requestReset(AdminRecoveryDTO.StartReset data);
    Response<Void> reset(AdminRecoveryDTO.ConfirmReset data);
}
