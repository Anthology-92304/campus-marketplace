package campus.user;

import static campus.user.Support.*;
import java.util.*;
import java.time.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.transaction.annotation.Transactional;

import org.springframework.stereotype.Service;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import java.nio.charset.StandardCharsets;

@Service
class Accounts {
    private final Support s;
    private final BCryptPasswordEncoder bcrypt = new BCryptPasswordEncoder();
    private final String dummy = bcrypt.encode(UUID.randomUUID().toString());

    Accounts(Support s) { this.s = s; }

    String encode(String password) {
        require(password != null && password.length() >= 8 && !password.isBlank()
                && password.getBytes(StandardCharsets.UTF_8).length <= 72, "密码至少 8 个字符，最长 72 字节");
        return bcrypt.encode(password);
    }

    long create(String contact, String password, String nickname, String role) {
        long id = s.insert("INSERT INTO um_user(account,password_hash,nickname) VALUES(?,?,?)",
                account(contact), encode(password), nickname);
        s.db.update("INSERT INTO um_role VALUES(?,?)", id, role);
        s.audit(id, "REGISTER", id);
        return id;
    }

    void password(long uid, String password) {
        String saved = s.db.queryForObject("SELECT password_hash FROM um_user WHERE id=? FOR UPDATE", String.class, uid);
        verify("user:" + uid, password, saved);
    }

    void verify(String subject, String password, String saved) {
        String key = hash(subject);
        s.db.update("DELETE FROM um_attempt WHERE subject=? AND until_at<=CURRENT_TIMESTAMP", key);
        if (s.exists("SELECT subject FROM um_attempt WHERE subject=? AND failures>=5", key))
            throw new Fault(429, "尝试过多，请稍后重试");
        if (password == null || password.getBytes(StandardCharsets.UTF_8).length > 72
                || !bcrypt.matches(password, saved == null ? dummy : saved) || saved == null) {
            s.db.update("""
                INSERT INTO um_attempt(subject, failures, until_at) VALUES(?,1,?)
                ON DUPLICATE KEY UPDATE failures=failures+1
                """, key, after(Duration.ofMinutes(15)));
            throw new Denied();
        }
        s.db.update("DELETE FROM um_attempt WHERE subject=?", key);
    }

    void logoutAll(long id) {
        s.db.update("UPDATE um_session SET revoked=true WHERE user_id=?", id);
    }

    long current(String header) {
        if (header == null || !header.matches("Bearer [0-9a-f]{64}")) throw new Fault(401,"请先登录");
        var rows = s.db.queryForList("""
            SELECT u.id FROM um_user u JOIN um_session t ON u.id=t.user_id
            WHERE t.digest=? AND t.revoked=false AND t.expires>CURRENT_TIMESTAMP AND u.closed=false
            FOR UPDATE
            """, Long.class, hash(header.substring(7)));
        if (rows.isEmpty()) throw new Fault(401,"登录已失效");
        long uid = rows.get(0);
        if (restricted(uid,"LOGIN")) throw new Fault(403,"账号已冻结");
        return uid;
    }

    boolean restricted(long uid, String action) {
        return s.exists("""
            SELECT id FROM um_restriction WHERE user_id=? AND released_at IS NULL
            AND (expires IS NULL OR expires>CURRENT_TIMESTAMP) AND (kind='FREEZE' OR scope=?)
            """, uid, action);
    }

    boolean admin(long uid) {
        return s.exists("SELECT user_id FROM um_role WHERE user_id=? AND role_name='ADMIN'", uid);
    }

    void checkAdmin(long actor) {
        if (!admin(actor)) throw new Fault(403,"需要管理员权限");
    }

    Map<String,Object> permissions(long uid) {
        var roles = s.db.queryForList("SELECT role_name FROM um_role WHERE user_id=?", String.class, uid);
        boolean verified = s.exists("SELECT id FROM um_user WHERE id=? AND campus='APPROVED'",uid);
        var actions = s.db.queryForList("""
            SELECT DISTINCT p.action_code FROM um_permission p JOIN um_role r ON p.role_name=r.role_name
            WHERE r.user_id=?
            """, String.class,uid).stream().filter(a -> verified && !restricted(uid,a)).toList();
        var points = s.db.queryForList("SELECT point_id FROM um_scope WHERE staff=? AND revoked_at IS NULL",
                Long.class,uid);
        if (!roles.contains("RECYCLE_STAFF") || restricted(uid,"RECYCLE")) points.clear();
        return Map.of("roles",roles,"permissions",actions,"eligible",actions.contains("GIFT") && actions.contains("MESSAGE"),
                "moderator",admin(uid),"pointIds",points);
    }
}

// Preserve failed attempt counters while rolling back other business errors.
class Denied extends Fault {
    Denied() { super(400, "账号、密码或验证码无效"); }
}
