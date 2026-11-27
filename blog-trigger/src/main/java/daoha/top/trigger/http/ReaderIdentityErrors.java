package daoha.top.trigger.http;

import daoha.top.api.response.Response;
import daoha.top.domain.identity.service.ReaderAccessException;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/** 读者身份错误也适用于受读者身份保护的评论接口。 */
@RestControllerAdvice
public class ReaderIdentityErrors {
    @ExceptionHandler(ReaderAccessException.class)
    public ResponseEntity<Response<Void>> handle(ReaderAccessException failure) {
        int status = switch (failure.reason()) {
            case UNAUTHORIZED -> 401;
            case TOO_MANY -> 429;
            case UNAVAILABLE -> 503;
        };
        return ResponseEntity.status(status).body(new Response<>("0" + status, failure.getMessage(), null));
    }
}
