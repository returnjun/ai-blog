package daoha.top.trigger.http;

import daoha.top.domain.identity.model.entity.AdminIdentity;
import daoha.top.domain.identity.service.AdminIdentityService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

import java.io.Serializable;
import java.time.LocalDateTime;

/** 身份来自服务端会话。每次请求读取当前账号状态与版本，在同一次请求中复用验证结果。 */
@Component
public class AdminSession {
    private static final String SESSION_KEY = AdminSession.class.getName() + ".login";
    private static final String REQUEST_KEY = AdminSession.class.getName() + ".verified";
    private final ObjectProvider<HttpServletRequest> requests;
    private final AdminIdentityService identities;

    private record Login(long id, LocalDateTime revision) implements Serializable {}

    public AdminSession(ObjectProvider<HttpServletRequest> requests, AdminIdentityService identities) {
        this.requests = requests;
        this.identities = identities;
    }

    void signIn(AdminIdentity identity) {
        HttpServletRequest request = requests.getObject();
        signOut();
        request.getSession(true).setAttribute(SESSION_KEY, new Login(identity.id(), identity.revision()));
        request.setAttribute(REQUEST_KEY, identity);
    }

    void signOut() {
        HttpServletRequest request = requests.getObject();
        HttpSession session = request.getSession(false);
        if (session != null) {
            try {
                session.invalidate();
            } catch (IllegalStateException alreadyLoggedOut) {
                // 同一会话的另一请求已完成退出。
            }
        }
        request.removeAttribute(REQUEST_KEY);
    }

    AdminIdentity authenticated() {
        HttpServletRequest request = requests.getObject();
        if (request.getAttribute(REQUEST_KEY) instanceof AdminIdentity identity) {
            return identity;
        }
        HttpSession session = request.getSession(false);
        if (session == null) {
            return null;
        }
        Object savedLogin;
        try {
            savedLogin = session.getAttribute(SESSION_KEY);
        } catch (IllegalStateException alreadyLoggedOut) {
            return null;
        }
        if (!(savedLogin instanceof Login login)) return null;
        AdminIdentity identity = identities.findEnabled(login.id()).orElse(null);
        if (identity == null || !identity.revision().equals(login.revision())) {
            signOut();
            return null;
        }
        request.setAttribute(REQUEST_KEY, identity);
        return identity;
    }

    /** 公共媒体读取可识别已登录所有者；匿名或已失效时返回 null。 */
    public Long optionalId() {
        AdminIdentity identity = authenticated();
        return identity == null ? null : identity.id();
    }

    /** 供已经过统一认证的后台入口获取可信的管理员 ID。 */
    public long currentId() {
        if (requests.getObject().getAttribute(REQUEST_KEY) instanceof AdminIdentity identity) {
            return identity.id();
        }
        throw new IllegalStateException("管理操作需要先经过后台身份校验");
    }
}
