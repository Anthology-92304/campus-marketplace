package campus.recycle;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.bind.ServletRequestBindingException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.http.converter.HttpMessageNotReadableException;

record Reply(int code, String msg, Object data) {
    static Reply ok(Object data) { return new Reply(0,"OK",data); }
}

class Fault extends RuntimeException {
    final int status;
    Fault(int status, String message) { super(message); this.status=status; }

    static void check(boolean condition,int status,String message) {
        if (!condition) throw new Fault(status,message);
    }
}

@RestControllerAdvice
class Api {
    @ExceptionHandler(Fault.class)
    ResponseEntity<Reply> error(Fault e) {
        return ResponseEntity.status(e.status).body(new Reply(e.status,e.getMessage(),null));
    }

    @ExceptionHandler({ServletRequestBindingException.class, MethodArgumentTypeMismatchException.class,
                       HttpMessageNotReadableException.class})
    ResponseEntity<Reply> invalid(Exception e) {
        if (e instanceof MissingRequestHeaderException h && h.getHeaderName().equalsIgnoreCase("Authorization"))
            return error(new Fault(401,"请先登录"));
        return error(new Fault(400,"参数缺失或格式错误"));
    }
}
