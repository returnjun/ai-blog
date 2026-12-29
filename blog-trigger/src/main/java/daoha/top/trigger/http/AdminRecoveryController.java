package daoha.top.trigger.http;

import daoha.top.api.IAdminRecoveryService;
import daoha.top.api.dto.AdminRecoveryDTO;
import daoha.top.api.response.Response;
import daoha.top.domain.identity.service.AdminRecoveryService;
import daoha.top.types.exception.SiteException;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/admin")
public class AdminRecoveryController implements IAdminRecoveryService {
    private final AdminRecoveryService recovery;
    private final AdminSession session;
    private final IdentityLimits limits;

    public AdminRecoveryController(AdminRecoveryService recovery, AdminSession session, IdentityLimits limits) {
        this.recovery = recovery;
        this.session = session;
        this.limits = limits;
    }

    @Override @GetMapping("/recovery-email")
    public Response<AdminRecoveryDTO.EmailStatus> emailStatus() {
        String address = recovery.maskedEmail(session.authenticated());
        return new Response<>("0000", "成功", new AdminRecoveryDTO.EmailStatus(address != null, address));
    }

    @Override @PostMapping("/recovery-email/code")
    public Response<Void> requestBinding(@RequestBody AdminRecoveryDTO.StartBinding data) {
        var owner = session.authenticated();
        limits.check("admin-bind-code", owner.username(), 5, 20);
        recovery.requestBinding(owner, data.email(), data.currentPassword());
        return new Response<>("0000", "请查收绑定邮箱验证码", null);
    }

    @Override @PutMapping("/recovery-email")
    public Response<AdminRecoveryDTO.EmailStatus> bind(@RequestBody AdminRecoveryDTO.ConfirmBinding data) {
        var owner = session.authenticated();
        limits.check("admin-bind", owner.username(), 12, 40);
        if (!recovery.bind(owner, data.email(), data.code())) throw invalidCode();
        return emailStatus();
    }

    @Override @PostMapping("/password-recovery/code")
    public Response<Void> requestReset(@RequestBody AdminRecoveryDTO.StartReset data) {
        limits.check("admin-reset-code", data.username(), 5, 20);
        recovery.requestReset(data.username(), data.email());
        return new Response<>("0000", "若账号与已绑定的找回邮箱匹配，验证码将发送至该邮箱", null);
    }

    @Override @PostMapping("/password-recovery")
    public Response<Void> reset(@RequestBody AdminRecoveryDTO.ConfirmReset data) {
        limits.check("admin-reset", data.username(), 12, 40);
        if (!recovery.reset(data.username(), data.email(), data.code(), data.newPassword())) throw invalidCode();
        return new Response<>("0000", "密码已重置，请使用新密码登录写作台", null);
    }

    private SiteException invalidCode() {
        return SiteException.invalid("验证码无效或已过期，请核对邮箱和最新验证码，或重新获取");
    }
}
