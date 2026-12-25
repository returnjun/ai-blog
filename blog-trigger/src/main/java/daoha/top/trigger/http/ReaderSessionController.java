package daoha.top.trigger.http;

import daoha.top.api.IReaderSessionService;
import daoha.top.api.dto.ReaderAuthDTO;
import daoha.top.api.response.Response;
import daoha.top.domain.identity.model.entity.ReaderIdentity;
import daoha.top.domain.identity.model.valobj.ReaderChallenge;
import daoha.top.domain.identity.service.ReaderIdentityService;
import org.springframework.web.bind.annotation.*;

/** 邮箱先行，验证后才设置密码。公开请求使用一致提示，避免泄露读者是否注册。 */
@RestController
@RequestMapping("/api/v1/reader")
public class ReaderSessionController implements IReaderSessionService {
    private final ReaderIdentityService accounts;
    private final ReaderSession session;
    private final ReaderIdentityLimits limits;
    private final InteractionAuthorGuard authors;

    public ReaderSessionController(ReaderIdentityService accounts, ReaderSession session, ReaderIdentityLimits limits,
                                   InteractionAuthorGuard authors) {
        this.accounts = accounts;
        this.session = session;
        this.limits = limits;
        this.authors = authors;
    }

    @Override @PostMapping("/registration")
    public Response<Void> register(@RequestBody ReaderAuthDTO.Email data) {
        limits.check("register", data.email(), 3, 15);
        accounts.issue(data.email(), ReaderChallenge.VERIFY);
        return ok("如果该邮箱可以注册，验证码将发送到你的邮箱");
    }

    @Override @PostMapping("/verification")
    public Response<Void> verify(@RequestBody ReaderAuthDTO.Verify data) {
        limits.check("verify", data.email(), 10, 40);
        accounts.verify(data.email(), data.code(), data.nickname(), data.password());
        return ok("注册完成，请登录");
    }

    @Override @PostMapping("/session")
    public Response<ReaderAuthDTO.Profile> login(@RequestBody ReaderAuthDTO.Login data) {
        limits.check("login", data.email(), 12, 60);
        return profile(session.login(data.email(), data.password()));
    }

    @Override @GetMapping("/session")
    public Response<ReaderAuthDTO.Profile> current() { return profile(session.require()); }

    @Override @DeleteMapping("/session")
    public Response<Void> logout() {
        // 同一浏览器的其他标签可能已登录另一位读者。拒绝旧页面的退出意图，不清除新会话。
        var reader = session.current();
        authors.check(reader == null ? null : InteractionAuthorGuard.reader(reader.id()));
        session.logout();
        return ok("读者账号已退出");
    }

    @Override @PostMapping("/password/forgot")
    public Response<Void> forgot(@RequestBody ReaderAuthDTO.Email data) {
        limits.check("forgot", data.email(), 3, 15);
        accounts.issue(data.email(), ReaderChallenge.RESET);
        return ok("如果该邮箱可以重设密码，验证码将发送到你的邮箱");
    }

    @Override @PostMapping("/password/reset")
    public Response<Void> reset(@RequestBody ReaderAuthDTO.Reset data) {
        limits.check("reset", data.email(), 10, 40);
        accounts.reset(data.email(), data.code(), data.password());
        return ok("密码已更新，请重新登录");
    }

    private Response<Void> ok(String message) { return new Response<>("0000", message, null); }
    private Response<ReaderAuthDTO.Profile> profile(ReaderIdentity reader) {
        return new Response<>("0000", "成功", new ReaderAuthDTO.Profile(reader.id(), reader.nickname(), reader.email()));
    }
}
