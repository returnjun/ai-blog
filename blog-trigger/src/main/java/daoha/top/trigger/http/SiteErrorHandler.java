package daoha.top.trigger.http;

import daoha.top.api.response.Response;
import daoha.top.types.exception.SiteException;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.dao.DuplicateKeyException;

@RestControllerAdvice
public class SiteErrorHandler {
    @ExceptionHandler(SiteException.class)
    public ResponseEntity<Response<Void>> businessError(SiteException error) {
        return switch (error.kind()) {
            case INVALID -> error(400, "0002", error.getMessage());
            case NOT_FOUND -> error(404, "0404", error.getMessage());
            case CONFLICT -> error(409, "0409", error.getMessage());
        };
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<Response<Void>> badJson() { return error(400, "0002", "请求数据格式不正确"); }

    @ExceptionHandler(DuplicateKeyException.class)
    public ResponseEntity<Response<Void>> duplicate() { return error(409, "0409", "名称、网址标识或存储位置已存在"); }

    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public ResponseEntity<Response<Void>> tooLarge() { return error(413, "0413", "单个文件最多 25 MB"); }

    private ResponseEntity<Response<Void>> error(int status, String code, String info) {
        return ResponseEntity.status(status).body(new Response<>(code, info, null));
    }
}
