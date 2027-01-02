package campus.trade;

import static campus.trade.Db.*;

import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import org.springframework.context.annotation.*;
import org.springframework.http.*;
import org.springframework.scheduling.annotation.*;
import org.springframework.stereotype.*;
import org.springframework.web.bind.annotation.*;

interface Common {
  long user(String token);

  boolean admin(long uid);

  Row profile(long uid);

  void files(long uid, Object refs);

  void audit(long item, int version);

  // Enqueue locally only. The platform owns delivery, recipient de-duplication and retries.
  void notify(long uid, String event, long ref);
}

@RestControllerAdvice
class Errors {
  @ExceptionHandler(Fault.class)
  ResponseEntity<Row> fail(Fault e) {
    return ResponseEntity.status(e.status)
        .body(row("code", e.status, "msg", e.getMessage(), "data", null));
  }

  @ExceptionHandler({
    org.springframework.web.bind.ServletRequestBindingException.class,
    org.springframework.http.converter.HttpMessageNotReadableException.class,
    org.springframework.web.method.annotation.MethodArgumentTypeMismatchException.class,
    IllegalArgumentException.class,
    ArithmeticException.class,
    java.time.DateTimeException.class,
    org.springframework.dao.DataIntegrityViolationException.class
  })
  ResponseEntity<Row> invalid(Exception e) {
    return fail(new Fault(400, "请核对输入参数"));
  }
}
