package campus.recycle;

import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;
import static campus.recycle.Fault.check;

@RestController
@ConditionalOnProperty(name="campus.recycle-key")
class ClosureEndpoint {
    private final JdbcTemplate db;
    private final String key;

    ClosureEndpoint(JdbcTemplate db,@Value("${campus.recycle-key}") String key) {
        if (key.isBlank() || key.length()<24) throw new IllegalArgumentException("回收服务密钥过短");
        this.db=db;
        this.key=key;
    }

    @GetMapping("/internal/closure/{uid}")
    List<String> blockers(@PathVariable long uid,@RequestHeader("X-Campus-Key") String secret) {
        check(key.equals(secret),403,"服务凭证无效");
        boolean pending=db.queryForObject("""
            SELECT EXISTS (SELECT 1 FROM recycle_application
                WHERE (applicant_id=? OR handler_id=?)
                AND status IN ('待受理','已预约','回收中','待用户确认'))
            """,Boolean.class,uid,uid);
        return pending ? List.of("请先处理未完成的回收申请或交接") : List.of();
    }
}
