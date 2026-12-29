package daoha.top.trigger.http;

import daoha.top.api.response.Response;
import daoha.top.domain.identity.service.IdentityAccessException;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/** 身份校验、频率限制和邮件服务错误统一映射为 HTTP 响应。 */
@RestControllerAdvice
public class IdentityErrors {
    @ExceptionHandler(IdentityAccessException.class)
    public ResponseEntity<Response<Void>> handle(IdentityAccessException failure) {
        int status = switch (failure.reason()) {
            case UNAUTHORIZED -> 401;
            case TOO_MANY -> 429;
            case UNAVAILABLE -> 503;
        };
        return ResponseEntity.status(status).body(new Response<>("0" + status, failure.getMessage(), null));
    }
}
