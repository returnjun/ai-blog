package daoha.top.trigger.http;

import daoha.top.types.exception.SiteException;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

/** 跨标签页切换账号时，校验表单打开时的身份。此请求头只作前置条件，授权始终取自当前会话。 */
@Component
final class InteractionAuthorGuard {
    private final ObjectProvider<HttpServletRequest> requests;

    InteractionAuthorGuard(ObjectProvider<HttpServletRequest> requests) {
        this.requests = requests;
    }

    static String reader(long id) { return "READER:" + id; }
    static String owner(long id) { return "OWNER:" + id; }

    void check(String current) {
        String expected = requests.getObject().getHeader("X-Blog-Expected-Author");
        if (expected != null && !expected.equals(current)) {
            throw SiteException.conflict("发言账号已切换，本次操作未执行。请切回原账号后重试，或刷新页面确认当前账号。");
        }
    }
}
