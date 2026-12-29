package daoha.top.trigger.http;

import com.fasterxml.jackson.databind.ObjectMapper;
import daoha.top.api.response.Response;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.cors.CorsUtils;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.io.IOException;

/** 后台入口共享服务端身份验证。自定义请求头配合同源校验保护所有写操作，包括登录。 */
@Configuration
public class AdminAccessConfiguration implements WebMvcConfigurer, HandlerInterceptor {
    private final AdminSession session;
    private final ObjectMapper json;

    public AdminAccessConfiguration(AdminSession session, ObjectMapper json) {
        this.session = session;
        this.json = json;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(new HandlerInterceptor() {
            @Override
            public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) throws IOException {
                response.setHeader("Cache-Control", "no-store");
                String method = request.getMethod();
                boolean write = !"GET".equals(method) && !"HEAD".equals(method);
                if (!sameOrigin(request) || (write && !"1".equals(request.getHeader("X-Blog-Request")))) {
                    return deny(response, 403, "0403", "请从本站页面发起请求");
                }
                return true;
            }
        }).addPathPatterns("/api/v1/admin/**", "/api/v1/reader/**", "/api/v1/analytics/**",
                "/api/v1/articles/*/comments", "/api/v1/decisions/**", "/api/v1/albums/**",
                "/api/v1/activity", "/api/v1/friend-links");
        registry.addInterceptor(this).addPathPatterns("/api/v1/admin/**");
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler)
            throws IOException {
        boolean publicAction = "POST".equals(request.getMethod())
                && handler instanceof HandlerMethod endpoint && isPublicAction(endpoint);
        if (!publicAction && session.authenticated() == null) {
            return deny(response, 401, "0401", "请先登录");
        }
        return true;
    }

    // 只为登录和找回密码的两个 POST 操作放行。绑定邮箱和更改密码仍须站主会话。
    private boolean isPublicAction(HandlerMethod endpoint) {
        String method = endpoint.getMethod().getName();
        return (AdminSessionController.class.isAssignableFrom(endpoint.getBeanType()) && method.equals("login"))
                || (AdminRecoveryController.class.isAssignableFrom(endpoint.getBeanType())
                    && (method.equals("requestReset") || method.equals("reset")));
    }

    private boolean sameOrigin(HttpServletRequest request) {
        if ("cross-site".equals(request.getHeader("Sec-Fetch-Site"))) {
            return false;
        }
        try {
            return !CorsUtils.isCorsRequest(request);
        } catch (IllegalArgumentException invalidOrigin) {
            return false;
        }
    }

    private boolean deny(HttpServletResponse response, int status, String code, String message) throws IOException {
        response.setStatus(status);
        response.setContentType("application/json;charset=UTF-8");
        json.writeValue(response.getOutputStream(), new Response<>(code, message, null));
        return false;
    }
}
