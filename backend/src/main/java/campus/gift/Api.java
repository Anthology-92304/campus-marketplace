package campus.gift;

import java.util.Map;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;

@RestControllerAdvice
class Api {

  static Map<String, Object> ok(Object data) {
    return Map.of("code", 0, "msg", "ok", "data", data);
  }

  static class Failure extends RuntimeException {

    final int status;

    Failure(int status, String message) {
      super(message);
      this.status = status;
    }
  }

  static void require(boolean valid, int status, String message) {
    if (!valid) throw new Failure(status, message);
  }

  static class PlanConflict extends Failure {
    final Map<String, Object> latest;

    PlanConflict(Object version, Object status) {
      super(409, "预约已变更，请核对新安排");
      latest = Map.of("planVersion", version, "appointmentStatus", status);
    }
  }

  @ExceptionHandler(PlanConflict.class)
  ResponseEntity<?> planConflict(PlanConflict e) {
    return ResponseEntity.status(409).body(
      Map.of("code", "PLAN_VERSION_CONFLICT", "msg", e.getMessage(), "data", e.latest)
    );
  }

  @ExceptionHandler(Failure.class)
  ResponseEntity<?> failure(Failure e) {
    return ResponseEntity.status(e.status).body(Map.of("code", e.status, "msg", e.getMessage()));
  }

  @ExceptionHandler(
    {
      MethodArgumentNotValidException.class,
      HttpMessageNotReadableException.class,
      MethodArgumentTypeMismatchException.class,
      MaxUploadSizeExceededException.class,
      MissingServletRequestParameterException.class,
      org.springframework.web.multipart.support.MissingServletRequestPartException.class,
    }
  )
  ResponseEntity<?> badRequest(Exception e) {
    return failure(new Failure(400, "请检查必填信息、文件大小和参数格式"));
  }

  @ExceptionHandler(
    {
      org.springframework.dao.TransientDataAccessException.class,
      org.springframework.transaction.CannotCreateTransactionException.class,
    }
  )
  ResponseEntity<?> unavailable() {
    return failure(new Failure(503, "服务暂时繁忙，请稍后重试"));
  }

  @ExceptionHandler(DuplicateKeyException.class)
  ResponseEntity<?> duplicate() {
    return failure(new Failure(409, "记录已存在，请刷新后查看"));
  }
}
