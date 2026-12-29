package campus.user;

import static campus.user.Support.*;
import java.util.*;
import java.time.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.transaction.annotation.Transactional;

@RestController
@RequestMapping("/api/v1/admin")
@Transactional
class Administration {
    private final Accounts accounts;
    private final Support s;

    Administration(Support s, Accounts accounts) {
        this.accounts=accounts;
        this.s=s;
    }

    private long admin(String auth) {
        long uid=accounts.current(auth);
        accounts.checkAdmin(uid);
        return uid;
    }

    private void target(long actor,long uid) {
        require(uid!=actor,"不能对自己执行该操作");
        s.one("SELECT id FROM um_user WHERE id=? AND closed=false FOR UPDATE",uid);
    }

    @GetMapping("/users")
    Object users(@RequestHeader("Authorization") String token,@RequestParam(defaultValue="0") long after) {
        admin(token);
        return s.db.queryForList("""
            SELECT id,nickname,campus,closed FROM um_user WHERE id>? ORDER BY id LIMIT 100
            """,after);
    }

    @GetMapping("/users/{id}")
    Object user(@RequestHeader("Authorization") String token,@PathVariable long id) {
        admin(token);
        var result=s.one("SELECT id,nickname,campus,closed FROM um_user WHERE id=?",id);
        result.putAll(accounts.permissions(id));
        result.put("restrictions",s.db.queryForList("""
            SELECT id,kind,scope,reason,expires,released_at FROM um_restriction WHERE user_id=? ORDER BY id DESC
            """,id));
        return result;
    }

    @PutMapping("/users/{id}/roles")
    Object role(@RequestHeader("Authorization") String token,@PathVariable long id,@RequestBody Map<String,Object> body) {
        long actor=admin(token);
        target(actor,id);
        String role=Objects.toString(body.get("role"),"");
        if (body.get("roleIds") instanceof List<?> ids) {
            Set<?> chosen=new HashSet<>(ids);
            if (chosen.equals(Set.of("USER","RECYCLE_STAFF"))) role="RECYCLE_STAFF";
            else {
                require(ids.size()==1,"请指定一个有效角色集合");
                role=Objects.toString(ids.get(0),"");
            }
        }
        require(Set.of("USER","ADMIN","RECYCLE_STAFF").contains(role),"角色无效");
        require(!s.exists("SELECT id FROM um_scope WHERE staff=? AND revoked_at IS NULL",id),"请先撤销服务点授权");
        s.db.update("DELETE FROM um_role WHERE user_id=?",id);
        s.db.update("INSERT INTO um_role VALUES(?,?)",id,role);
        if ("RECYCLE_STAFF".equals(role)) s.db.update("INSERT INTO um_role VALUES(?,'USER')",id);
        accounts.logoutAll(id);
        s.audit(actor,"ROLE_"+role,id);
        return accounts.permissions(id);
    }

    @GetMapping("/roles")
    Object roles(@RequestHeader("Authorization") String token) {
        admin(token);
        return Map.of("USER",s.db.queryForList("SELECT action_code FROM um_permission WHERE role_name='USER'",String.class),
                "ADMIN",List.of("MANAGE"),"RECYCLE_STAFF",List.of("POINT_TASKS"));
    }

    @GetMapping("/permissions")
    Object permissions(@RequestHeader("Authorization") String token) {
        admin(token);
        return Setup.ACTIONS;
    }

    @PutMapping("/roles/USER/permissions")
    Object configure(@RequestHeader("Authorization") String token,@RequestBody Object payload) {
        Object codes=payload instanceof Map<?,?> values?values.get("permissionIds"):payload;
        require(codes instanceof List<?>,"请提供权限列表");
        Set<String> actions=new TreeSet<>();
        for (Object item:(List<?>)codes) actions.add(String.valueOf(item));
        long actor=admin(token);
        require(Setup.ACTIONS.containsAll(actions),"权限无效");
        s.db.update("DELETE FROM um_permission WHERE role_name='USER'");
        for (String action : actions) s.db.update("INSERT INTO um_permission VALUES('USER',?)",action);
        s.audit(actor,"USER_PERMISSIONS",actor);
        return actions;
    }

    @PostMapping("/users/{id}/restrictions")
    Object restrict(@RequestHeader("Authorization") String token,@PathVariable long id,@RequestBody Map<String,String> body) {
        long actor=admin(token);
        target(actor,id);
        require(!accounts.admin(id),"请先移交管理权限");
        String kind=body.containsKey("type")?field(body,"type",20):field(body,"kind",20);
        require(Set.of("LIMIT","FREEZE").contains(kind),"限制类型错误");
        boolean freeze="FREEZE".equals(kind);
        String scope=freeze?"ALL":field(body,"scope",30);
        require(freeze || Setup.ACTIONS.contains(scope),"限制范围错误");
        String days=body.getOrDefault("days","0");
        require(days.matches("[0-9]{1,3}"),"期限为 0 到 999 天，0 表示长期");
        java.sql.Timestamp expiry="0".equals(days)?null:after(Duration.ofDays(Integer.parseInt(days)));
        if (body.get("expireTime")!=null) {
            try {
                expiry=java.sql.Timestamp.from(Instant.parse(body.get("expireTime")));
                require(expiry.toInstant().isAfter(Instant.now()),"截止时间须晚于当前时间");
            } catch (java.time.format.DateTimeParseException ex) {
                throw new Fault(400,"请提供 ISO 8601 截止时间");
            }
        }
        long rid=s.insert("INSERT INTO um_restriction(user_id,operator_id,kind,scope,reason,expires) VALUES(?,?,?,?,?,?)",
                id,actor,kind,scope,field(body,"reason",300),expiry);
        if (freeze) accounts.logoutAll(id);
        s.audit(actor,kind,rid);
        return Map.of("restrictionId",rid,"status","ACTIVE");
    }

    @PostMapping("/restrictions/{id}/release")
    void release(@RequestHeader("Authorization") String token,@PathVariable long id,@RequestBody Map<String,String> body) {
        long actor=admin(token);
        require(s.db.update("""
            UPDATE um_restriction SET released_at=CURRENT_TIMESTAMP,released_by=?,release_reason=?
            WHERE id=? AND released_at IS NULL AND user_id<>?
            """,actor,field(body,"reason",300),id,actor)==1,"限制不存在或已解除");
        s.audit(actor,"RELEASE",id);
    }

    private void pointAccess(long actor,long point) {
        if (!s.exists("SELECT point_id FROM um_point_admin WHERE point_id=? AND manager_id=? AND enabled=true FOR UPDATE",point,actor))
            throw new Fault(404,"未找到可管理的回收点");
    }

    @GetMapping("/recycle-service-points/{point}/staff-grants")
    Object grants(@RequestHeader("Authorization") String token,@PathVariable long point) {
        pointAccess(admin(token),point);
        return s.db.queryForList("""
            SELECT id,point_id,staff,revoked_at FROM um_scope WHERE point_id=? ORDER BY id DESC
            """,point).stream().map(row -> Map.of("grantId",row.get("id"),"pointId",point,
                "staffLabel","工作人员尾号 "+String.format("%04d",((Number)row.get("staff")).longValue()%10000),
                "status",row.get("revoked_at")==null?"ACTIVE":"REVOKED")).toList();
    }

    @PostMapping("/recycle-service-points/{point}/staff-grants")
    Object grant(@RequestHeader("Authorization") String token,@PathVariable long point,@RequestBody Map<String,String> body) {
        long actor=admin(token);
        pointAccess(actor,point);
        String staff=field(body,"staffUserId",18);
        require(staff.matches("[1-9][0-9]*") && point>0,"服务点或人员编号无效");
        long uid=Long.parseLong(staff);
        target(actor,uid);
        require(s.exists("SELECT user_id FROM um_role WHERE user_id=? AND role_name='RECYCLE_STAFF'",uid)
                && !accounts.restricted(uid,"LOGIN"),"请先设置回收工作人员角色");
        var active=s.db.queryForList("SELECT id FROM um_scope WHERE point_id=? AND staff=? AND revoked_at IS NULL",Long.class,point,uid);
        if (!active.isEmpty()) return Map.of("grantId",active.get(0),"status","ACTIVE");
        long id=s.insert("INSERT INTO um_scope(point_id,staff,operator_id) VALUES(?,?,?)",point,uid,actor);
        s.audit(actor,"GRANT",id);
        return Map.of("grantId",id,"status","ACTIVE");
    }

    @PostMapping("/recycle-service-points/{point}/staff-grants/{id}/revoke")
    Object revoke(@RequestHeader("Authorization") String token,@PathVariable long point,@PathVariable long id,
                @RequestBody Map<String,String> body) {
        long actor=admin(token);
        pointAccess(actor,point);
        var current=s.one("SELECT id,revoked_at FROM um_scope WHERE id=? AND point_id=? FOR UPDATE",id,point);
        if (current.get("revoked_at")!=null) return Map.of("grantId",id,"status","REVOKED");
        require(s.db.update("""
            UPDATE um_scope SET revoked_at=CURRENT_TIMESTAMP,revoked_by=?,reason=?
            WHERE id=? AND point_id=? AND revoked_at IS NULL
            """,actor,field(body,"reason",300),id,point)==1,"授权不存在或已撤销");
        s.audit(actor,"REVOKE",id);
        return Map.of("grantId",id,"status","REVOKED");
    }
}
