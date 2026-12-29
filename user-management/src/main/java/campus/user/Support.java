package campus.user;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.sql.*;
import java.time.*;
import java.util.*;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.*;
import org.springframework.stereotype.Component;
import org.springframework.web.bind.annotation.*;

@RestControllerAdvice
class Errors {
    @ExceptionHandler(org.springframework.web.bind.MissingRequestHeaderException.class)
    ResponseEntity<?> missing() {
        return ResponseEntity.status(401).body(Map.of("message", "请提供登录凭证"));
    }

    @ExceptionHandler(Fault.class)
    ResponseEntity<?> error(Fault e) {
        return ResponseEntity.status(e.status).body(Map.of("message", e.getMessage()));
    }

    @ExceptionHandler(DuplicateKeyException.class)
    ResponseEntity<?> duplicate() {
        return ResponseEntity.status(409).body(Map.of("message", "账号、学号或授权已存在"));
    }
}

class Fault extends RuntimeException {
    final int status;
    Fault(int status, String message) {
        super(message);
        this.status = status;
    }
}

@Component
class Support {
    final JdbcTemplate db;
    private final SecureRandom random = new SecureRandom();

    Support(JdbcTemplate db) { this.db = db; }

    static void require(boolean ok, String message) {
        if (!ok) throw new Fault(400, message);
    }

    static String field(Map<String,String> body, String key, int max) {
        String value = Objects.toString(body.get(key), "").strip();
        require(!value.isEmpty() && value.length() <= max, "请检查字段 " + key);
        return value;
    }

    static String account(String input) {
        String value = Objects.toString(input, "").strip().toLowerCase(Locale.ROOT);
        require(value.length() <= 254 && value.matches("1[3-9][0-9]{9}|[a-z0-9._%+-]+@[a-z0-9.-]+[.][a-z]{2,}"), "请填写手机号或邮箱");
        return value;
    }

    static String hash(String text) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    String token() {
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        return HexFormat.of().formatHex(bytes);
    }

    static Timestamp after(Duration duration) {
        return Timestamp.from(Instant.now().plus(duration));
    }

    long insert(String sql, Object... args) {
        KeyHolder keys = new GeneratedKeyHolder();
        db.update(connection -> {
            PreparedStatement ps = connection.prepareStatement(sql, new String[]{"id"});
            for (int i = 0; i < args.length; i++) ps.setObject(i+1, args[i]);
            return ps;
        }, keys);
        return keys.getKey().longValue();
    }

    Map<String,Object> one(String sql, Object... args) {
        return db.queryForList(sql, args).stream().findFirst()
                .orElseThrow(() -> new Fault(404, "记录不存在"));
    }

    boolean exists(String sql, Object... args) {
        return !db.queryForList(sql, args).isEmpty();
    }

    void audit(long actor, String event, long target) {
        db.update("INSERT INTO um_audit(actor,event_type,target_id) VALUES(?,?,?)", actor, event, target);
    }
}
