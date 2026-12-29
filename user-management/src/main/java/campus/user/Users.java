package campus.user;

import static campus.user.Support.*;
import java.util.*;
import java.time.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.transaction.annotation.Transactional;

import org.springframework.core.env.Environment;

@RestController
@RequestMapping("/api/v1")
@Transactional(noRollbackFor=Denied.class)
class Users {
    private final Support s;
    private final Accounts accounts;
    private final AuthController auth;
    private final List<ClosureCheck> checks;
    private final boolean local;

    Users(Support s, Accounts accounts, AuthController auth, List<ClosureCheck> checks, Environment env) {
        this.s=s;
        this.accounts=accounts;
        this.auth=auth;
        this.checks=checks;
        local=env.matchesProfiles("local");
    }

    @GetMapping("/me")
    Object me(@RequestHeader("Authorization") String token) {
        long uid=accounts.current(token);
        var result=s.one("SELECT id,account,nickname,avatar,bio,share_contact,campus FROM um_user WHERE id=?",uid);
        result.putAll(accounts.permissions(uid));
        result.put("restrictions",s.db.queryForList("""
            SELECT id,kind,scope,reason,expires FROM um_restriction WHERE user_id=? AND released_at IS NULL
            AND (expires IS NULL OR expires>CURRENT_TIMESTAMP)
            """,uid));
        return result;
    }

    @RequestMapping(path="/me/profile",method={RequestMethod.PATCH,RequestMethod.PUT})
    Object profile(@RequestHeader("Authorization") String token,@RequestBody Map<String,String> body) {
        long uid=accounts.current(token);
        var profile=s.one("SELECT nickname,bio,avatar,share_contact FROM um_user WHERE id=?",uid);
        String nickname=body.containsKey("nickname")?field(body,"nickname",32):(String)profile.get("nickname");
        String bio=Objects.toString(body.getOrDefault("bio",(String)profile.get("bio")),"").strip();
        String avatar=body.getOrDefault("avatarId",(String)profile.get("avatar"));
        String share=body.getOrDefault("shareContact",profile.get("share_contact").toString());
        require(bio.length()<=200 && avatar!=null && avatar.matches("[a-zA-Z0-9_-]{0,100}")
                && Set.of("true","false").contains(share),"简介、头像或隐私设置错误");
        s.db.update("UPDATE um_user SET nickname=?,bio=?,avatar=?,share_contact=? WHERE id=?",
                nickname,bio,avatar,Boolean.parseBoolean(share),uid);
        s.audit(uid,"PROFILE",uid);
        return me(token);
    }

    @GetMapping("/users/{id}/public-profile")
    Object profile(@RequestHeader("Authorization") String token,@PathVariable long id) {
        accounts.current(token);
        return s.one("""
            SELECT id,nickname,bio,avatar,campus,CASE WHEN share_contact THEN account ELSE NULL END AS contact
            FROM um_user WHERE id=? AND closed=false
            """,id);
    }

    @GetMapping("/me/permissions")
    Object actions(@RequestHeader("Authorization") String token) {
        return accounts.permissions(accounts.current(token));
    }

    private List<String> blockers(long id) {
        var result=new ArrayList<String>();
        if (accounts.admin(id)) result.add("请先移交管理员权限");
        if (s.exists("SELECT id FROM um_scope WHERE staff=? AND revoked_at IS NULL",id)) result.add("请先解除回收点授权");
        if (s.exists("""
                SELECT a.id FROM um_application a LEFT JOIN um_ticket t ON a.id=t.application_id
                WHERE a.user_id=? AND ((a.kind='CAMPUS' AND a.status='PENDING')
                OR (a.kind='RECOVERY' AND a.status IN ('PENDING','APPROVED') AND t.expires>CURRENT_TIMESTAMP))
                """,id))
            result.add("存在未完成申请");
        if (checks.isEmpty() && !local) result.add("尚未接入业务结清检查");
        for (ClosureCheck check : checks) result.addAll(check.blockers(id));
        return result;
    }

    @GetMapping("/me/closure-eligibility")
    Object eligibility(@RequestHeader("Authorization") String token) {
        var reasons=blockers(accounts.current(token));
        return Map.of("eligible",reasons.isEmpty(),"reasons",reasons,"blockers",reasons);
    }

    @PostMapping("/me/closure")
    void close(@RequestHeader("Authorization") String token,@RequestBody Map<String,String> body) {
        long uid=accounts.current(token);
        require("true".equals(body.get("confirmed")),"请确认注销");
        accounts.password(uid,body.get("password"));
        var reasons=blockers(uid);
        require(reasons.isEmpty(),String.join("、",reasons));
        String contact=s.db.queryForObject("SELECT account FROM um_user WHERE id=?",String.class,uid);
        auth.verify(body,contact,"CLOSE","");
        accounts.logoutAll(uid);
        s.db.update("""
            UPDATE um_user SET closed=true,account=?,nickname='已注销',avatar='',bio='',password_hash='',share_contact=false
            WHERE id=?
            ""","closed:"+s.token(),uid);
        s.db.update("UPDATE um_application SET material_id=NULL,real_name='',new_contact=NULL WHERE user_id=?",uid);
        s.db.update("DELETE FROM um_material WHERE owner_id=?",uid);
        s.db.update("DELETE FROM um_challenge WHERE account=?",contact);
        s.audit(uid,"CLOSE",uid);
    }
}
