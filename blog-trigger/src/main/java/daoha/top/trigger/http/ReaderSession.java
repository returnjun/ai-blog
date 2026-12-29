package daoha.top.trigger.http;

import daoha.top.domain.identity.model.entity.ReaderIdentity;
import daoha.top.domain.identity.service.IdentityAccessException;
import daoha.top.domain.identity.service.ReaderIdentityService;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.stereotype.Component;

import java.time.Duration;

/** 读者使用专属随机令牌 Cookie，登录和退出均不会影响管理员的 HttpSession。 */
@Component
public class ReaderSession {
    private static final String NAME = "BLOG_READER";
    private final ReaderIdentityService identities;
    private final ObjectProvider<HttpServletRequest> requests;
    private final ObjectProvider<HttpServletResponse> responses;
    private final boolean secureCookie;

    public ReaderSession(ReaderIdentityService identities, ObjectProvider<HttpServletRequest> requests,
                         ObjectProvider<HttpServletResponse> responses,
                         @Value("${personal-site.reader.secure-cookie:false}") boolean secureCookie) {
        this.identities = identities;
        this.requests = requests;
        this.responses = responses;
        this.secureCookie = secureCookie;
    }

    public ReaderIdentity login(String email, String password) {
        ReaderIdentityService.Login login = identities.login(email, password, token());
        writeCookie(login.token(), Duration.ofDays(7));
        return login.identity();
    }

    public ReaderIdentity current() { return identities.current(token()).orElse(null); }
    public ReaderIdentity require() {
        ReaderIdentity reader = current();
        if (reader == null) {
            throw new IdentityAccessException(IdentityAccessException.Reason.UNAUTHORIZED, "请先登录读者账号");
        }
        return reader;
    }
    public long requireReaderId() { return require().id(); }
    public void logout() {
        identities.logout(token());
        writeCookie("", Duration.ZERO);
    }

    private String token() {
        Cookie[] cookies = requests.getObject().getCookies();
        if (cookies != null) {
            for (Cookie cookie : cookies) {
                if (NAME.equals(cookie.getName())) return cookie.getValue();
            }
        }
        return null;
    }

    private void writeCookie(String value, Duration lifetime) {
        ResponseCookie cookie = ResponseCookie.from(NAME, value).path("/api/v1").httpOnly(true)
                .secure(secureCookie || requests.getObject().isSecure()).sameSite("Strict").maxAge(lifetime).build();
        responses.getObject().addHeader(HttpHeaders.SET_COOKIE, cookie.toString());
    }
}
