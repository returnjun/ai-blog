package daoha.top.trigger.http;

import daoha.top.api.IAdminSessionService;
import daoha.top.api.dto.AdminLoginRequestDTO;
import daoha.top.api.dto.AdminProfileDTO;
import daoha.top.api.response.Response;
import daoha.top.domain.identity.model.entity.AdminIdentity;
import daoha.top.domain.identity.service.AdminIdentityService;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.*;

/** 管理会话的唯一登录入口，已停用账号和错误凭据返回同样的响应。 */
@RestController
@RequestMapping("/api/v1/admin/session")
public class AdminSessionController implements IAdminSessionService {
    private final AdminIdentityService identities;
    private final AdminSession session;

    public AdminSessionController(AdminIdentityService identities, AdminSession session) {
        this.identities = identities;
        this.session = session;
    }

    @Override
    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    public Response<AdminProfileDTO> login(@RequestBody AdminLoginRequestDTO request) {
        AdminIdentity identity = identities.authenticate(request.username(), request.password())
                .orElseThrow(InvalidCredentials::new);
        session.signIn(identity);
        return profile(identity);
    }

    @Override
    @GetMapping
    public Response<AdminProfileDTO> current() {
        return profile(session.authenticated());
    }

    @Override
    @DeleteMapping
    public Response<Void> logout() {
        session.signOut();
        return new Response<>("0000", "已退出", null);
    }

    private Response<AdminProfileDTO> profile(AdminIdentity identity) {
        return new Response<>("0000", "成功", new AdminProfileDTO(identity.id(), identity.username(), identity.nickname()));
    }

    @ExceptionHandler(InvalidCredentials.class)
    @ResponseStatus(HttpStatus.UNAUTHORIZED)
    public Response<Void> failedLogin() {
        return new Response<>("0401", "账号或密码无效", null);
    }

    private static class InvalidCredentials extends RuntimeException {}
}
