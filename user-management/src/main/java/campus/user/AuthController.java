package campus.user;

import static campus.user.Support.*;
import java.util.*;
import java.time.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.core.env.Environment;

@RestController
@RequestMapping("/api/v1")
@Transactional(noRollbackFor=Denied.class)
class AuthController {
    private final Support s;
    private final Accounts accounts;
    private final ObjectProvider<CodeDelivery> delivery;
    private final boolean demo;
    private final SecureRandom random = new SecureRandom();

    AuthController(Support s, Accounts accounts, ObjectProvider<CodeDelivery> delivery, Environment env) {
        this.s=s;
        this.accounts=accounts;
        this.delivery=delivery;
        demo=env.matchesProfiles("local") && "127.0.0.1".equals(env.getProperty("server.address"));
    }

    @PostMapping("/auth/codes")
    Map<?,?> issue(@RequestBody Map<String,String> body) {
        String contact = account(body.get("account"));
        String purpose = field(body,"purpose",24);
        require(Set.of("REGISTER","RESET","OLD","NEW","CLOSE","RECOVER").contains(purpose),"验证码用途错误");
        if (s.exists("SELECT id FROM um_challenge WHERE account=? AND expires>?",contact,after(Duration.ofMinutes(4))))
            throw new Fault(429,"每分钟只能发送一次验证码");
        String id = UUID.randomUUID().toString();
        String code = Integer.toString(100000+random.nextInt(900000));
        var expiry = after(Duration.ofMinutes(5));
        s.db.update("INSERT INTO um_challenge(id,account,purpose,digest,expires) VALUES(?,?,?,?,?)",
                id,contact,purpose,hash(id+code),expiry);
        if (demo) return Map.of("challengeId",id,"expiresAt",expiry,"localCode",code);
        var provider = delivery.getIfAvailable();
        if (provider == null) throw new Fault(503,"未配置短信或邮件服务");
        provider.send(contact,code);
        return Map.of("challengeId",id,"expiresAt",expiry);
    }

    void verify(Map<String,String> body, String contact, String purpose, String prefix) {
        String id = field(body,prefix.isEmpty()?"challengeId":"oldChallengeId",40);
        String code = field(body,prefix.isEmpty()?"code":"oldCode",6);
        var rows = s.db.queryForList("""
            SELECT digest FROM um_challenge WHERE id=? AND account=? AND purpose=?
            AND used=false AND expires>CURRENT_TIMESTAMP AND attempts<5 FOR UPDATE
            """,String.class,id,contact,purpose);
        if (rows.isEmpty()) throw new Denied();
        if (!hash(id+code).equals(rows.get(0))) {
            s.db.update("UPDATE um_challenge SET attempts=attempts+1 WHERE id=?",id);
            throw new Denied();
        }
        s.db.update("UPDATE um_challenge SET used=true WHERE id=?",id);
    }

    @PostMapping("/auth/register")
    Map<?,?> register(@RequestBody Map<String,String> body) {
        require("true".equals(body.get("acceptedTerms")),"请阅读并同意用户协议");
        String contact = account(body.get("account"));
        verify(body,contact,"REGISTER","");
        return Map.of("userId",accounts.create(contact, body.get("password"),field(body,"nickname",32),"USER"));
    }

    @PostMapping("/auth/login")
    Map<?,?> login(@RequestBody Map<String,String> body) {
        String contact = account(body.get("account"));
        var rows = s.db.queryForList("SELECT id,password_hash FROM um_user WHERE account=? AND closed=false FOR UPDATE",contact);
        accounts.verify(contact, body.get("password"), rows.isEmpty()?null:(String) rows.get(0).get("password_hash"));
        long uid = ((Number) rows.get(0).get("id")).longValue();
        if (accounts.restricted(uid,"LOGIN")) throw new Fault(403,"账号已冻结");
        String token = s.token();
        var expiry = after(Duration.ofDays(7));
        String device = Objects.toString(body.get("device"),"默认设备");
        s.db.update("INSERT INTO um_session(user_id,digest,device,expires) VALUES(?,?,?,?)",
                uid,hash(token),device.substring(0,Math.min(96,device.length())),expiry);
        s.audit(uid,"LOGIN",uid);
        return Map.of("sessionToken",token,"accessToken",token,"expiresAt",expiry);
    }

    @GetMapping("/auth/sessions")
    Object sessions(@RequestHeader(value="Authorization",required=false) String auth) {
        return s.db.queryForList("""
            SELECT id,device,expires,digest=? AS is_current FROM um_session
            WHERE user_id=? AND revoked=false AND expires>CURRENT_TIMESTAMP
            """,hash(Objects.toString(auth,"").replaceFirst("^Bearer ","")),accounts.current(auth)).stream().map(item -> {
            item.put("deviceInfo",item.get("device"));
            item.put("expiresAt",item.get("expires"));
            item.put("current",item.get("is_current"));
            return item;
        }).toList();
    }

    @DeleteMapping("/auth/sessions/{id}")
    void logout(@RequestHeader("Authorization") String auth, @PathVariable String id) {
        long uid = accounts.current(auth);
        int count;
        if ("current".equals(id)) {
            count = s.db.update("UPDATE um_session SET revoked=true WHERE digest=?",hash(auth.substring(7)));
        } else {
            require(id.matches("[0-9]{1,18}"),"会话编号错误");
            count = s.db.update("UPDATE um_session SET revoked=true WHERE user_id=? AND id=?",uid,Long.parseLong(id));
        }
        require(count==1,"未找到该会话");
        s.audit(uid,"LOGOUT",uid);
    }

    @PostMapping("/auth/password-resets")
    void reset(@RequestBody Map<String,String> body) {
        String contact = account(body.get("account"));
        verify(body,contact,"RESET","");
        long uid = ((Number)s.one("SELECT id FROM um_user WHERE account=? AND closed=false FOR UPDATE",contact).get("id")).longValue();
        changePassword(uid,body.get("newPassword"));
    }

    private void invalidateRecovery(long uid) {
        s.db.update("""
            UPDATE um_application SET status='CANCELLED'
            WHERE user_id=? AND kind='RECOVERY' AND status IN ('PENDING','APPROVED')
            """,uid);
    }

    void changePassword(long uid, String password) {
        invalidateRecovery(uid);
        s.db.update("UPDATE um_user SET password_hash=? WHERE id=?",accounts.encode(password),uid);
        accounts.logoutAll(uid);
        s.audit(uid,"PASSWORD",uid);
    }

    @PutMapping("/me/password")
    void password(@RequestHeader("Authorization") String auth, @RequestBody Map<String,String> body) {
        long uid = accounts.current(auth);
        accounts.password(uid,body.get("oldPassword"));
        changePassword(uid,body.get("newPassword"));
    }

    @PutMapping("/me/contact")
    void contact(@RequestHeader("Authorization") String auth, @RequestBody Map<String,String> body) {
        long uid = accounts.current(auth);
        String old = s.db.queryForObject("SELECT account FROM um_user WHERE id=?",String.class,uid);
        String next = account(body.get("newContact"));
        require(!next.equals(old),"请填写新的联系方式");
        verify(body,old,"OLD","old");
        verify(body,next,"NEW","");
        s.db.update("UPDATE um_user SET account=? WHERE id=?",next,uid);
        accounts.logoutAll(uid);
        invalidateRecovery(uid);
        s.audit(uid,"CONTACT",uid);
    }
}
