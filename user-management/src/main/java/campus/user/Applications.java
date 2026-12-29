package campus.user;

import static campus.user.Support.*;
import java.util.*;
import java.time.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.transaction.annotation.Transactional;

import org.springframework.web.multipart.MultipartFile;
import org.springframework.http.*;
import java.io.IOException;

@RestController
@RequestMapping("/api/v1")
@Transactional(noRollbackFor=Denied.class)
class Applications {
    private final Support s;
    private final Accounts accounts;
    private final AuthController auth;
    private static final String SUMMARY = "id,user_id,kind,status,submitted_at,reason";

    Applications(Support s, Accounts accounts, AuthController auth) {
        this.s=s;
        this.accounts=accounts;
        this.auth=auth;
    }

    private long submit(long uid, String kind, String name, String student, String materialId, String contact) {
        require(name!=null && student!=null && !name.isBlank() && name.length()<=64 && student.matches("[a-zA-Z0-9_-]{4,32}"),"姓名或学号无效");
        long owner="CAMPUS".equals(kind)?uid:0;
        require(s.db.update("""
            UPDATE um_material SET claimed=true,owner_id=? WHERE id=? AND owner_id=?
            AND claimed=false AND expires>CURRENT_TIMESTAMP
            """,uid,materialId,owner)==1,"材料不存在、已使用或已过期");
        require(!s.exists("SELECT id FROM um_application WHERE user_id=? AND kind=? AND status='PENDING'",
                uid,kind),"已有待审核申请");
        long id=s.insert("""
            INSERT INTO um_application(user_id,kind,real_name,student_id,material_id,new_contact)
            VALUES(?,?,?,?,?,?)
            """,uid,kind,name.strip(),student.toUpperCase(Locale.ROOT),materialId,contact);
        s.audit(uid,"SUBMIT_"+kind,id);
        return id;
    }

    // The local material repository can be replaced by the shared private file service.
    private String upload(long owner,MultipartFile file) throws IOException {
        require(!file.isEmpty() && file.getSize()<=2097152,"请上传 2 MB 以内的图片");
        byte[] bytes=file.getBytes();
        require(isPng(bytes) || isJpeg(bytes),"仅支持 PNG 或 JPEG");
        String id=s.token();
        s.db.update("DELETE FROM um_material WHERE claimed=false AND expires<=CURRENT_TIMESTAMP");
        s.db.update("INSERT INTO um_material(id,owner_id,content_bytes,expires) VALUES(?,?,?,?)",
                id,owner,bytes,after(Duration.ofMinutes(15)));
        return id;
    }

    @PostMapping("/me/verification-materials")
    Object campusFile(@RequestHeader("Authorization") String token,@RequestParam MultipartFile material) throws IOException {
        return Map.of("materialId",upload(accounts.current(token),material));
    }

    @PostMapping("/auth/recovery-materials")
    Object recoveryFile(@RequestParam MultipartFile material,@RequestParam Map<String,String> form) throws IOException {
        String challenge=field(form,"challengeId",40);
        require(s.exists("SELECT id FROM um_challenge WHERE id=? AND purpose='RECOVER' AND used=false AND expires>CURRENT_TIMESTAMP",challenge),
                "请先获取申诉验证码");
        return Map.of("materialId",upload(0,material));
    }

    record Evidence(String realName, String studentId, List<String> materialIds) {
        String reference() {
            require(materialIds!=null && materialIds.size()==1,"请选择一份证明材料");
            return materialIds.get(0);
        }
    }

    private boolean isPng(byte[] data) {
        return HexFormat.of().formatHex(data,0,Math.min(8,data.length)).equals("89504e470d0a1a0a");
    }

    private boolean isJpeg(byte[] data) {
        return data.length>3 && data[0]==(byte)0xff && data[1]==(byte)0xd8 && data[2]==(byte)0xff;
    }

    @PostMapping(value="/me/campus-verifications",consumes="application/json")
    Object campusJson(@RequestHeader("Authorization") String token,@RequestBody Evidence body) {
        return campus(accounts.current(token),body.realName(),body.studentId(),body.reference());
    }

    @PostMapping(value="/me/campus-verifications",consumes="multipart/form-data")
    Object campus(@RequestHeader("Authorization") String token, @RequestParam String realName,
                  @RequestParam String studentId, @RequestParam MultipartFile material) throws IOException {
        long uid=accounts.current(token);
        return campus(uid,realName,studentId,upload(uid,material));
    }

    private Object campus(long uid,String realName,String studentId,String material) {
        require(!s.exists("SELECT user_id FROM um_binding WHERE user_id=?",uid),"已完成认证");
        long id=submit(uid,"CAMPUS",realName,studentId,material,null);
        s.db.update("UPDATE um_user SET campus='PENDING' WHERE id=?",uid);
        return Map.of("applicationId",id,"status","PENDING");
    }

    @GetMapping("/me/campus-verifications/latest")
    Object latest(@RequestHeader("Authorization") String token) {
        return s.one("SELECT "+SUMMARY+" FROM um_application WHERE user_id=? AND kind='CAMPUS' ORDER BY id DESC LIMIT 1",
                accounts.current(token));
    }

    // A review must never outlive the proof held by the applicant.
    void expireTickets() {
        s.db.update("""
            UPDATE um_application SET status='EXPIRED' WHERE kind='RECOVERY'
            AND status IN ('PENDING','APPROVED')
            AND id IN (SELECT application_id FROM um_ticket WHERE expires<=CURRENT_TIMESTAMP)
            """);
    }

    @PostMapping(value="/auth/recoveries",consumes="application/json")
    Object recoveryJson(@RequestBody Map<String,Object> input) {
        require(input.get("materialIds") instanceof List<?>,"请提交材料编号");
        var ids=(List<?>)input.get("materialIds");
        require(ids.size()==1 && ids.get(0) instanceof String,"请选择一份证明材料");
        Map<String,String> form=new HashMap<>();
        input.forEach((key,value)->form.put(key,Objects.toString(value,"")));
        return recovery(form,(String)ids.get(0));
    }

    @PostMapping(value="/auth/recoveries",consumes="multipart/form-data")
    Object recovery(@RequestParam Map<String,String> form, @RequestParam MultipartFile material) throws IOException {
        return recovery(form,upload(0,material));
    }

    private Object recovery(Map<String,String> form,String material) {
        expireTickets();
        String next=account(form.get("newContact"));
        require(!next.equals(account(form.get("account"))) && !s.exists("SELECT id FROM um_user WHERE account=?",next),"请使用未绑定的新账号");
        auth.verify(form,next,"RECOVER","");
        long uid=((Number)s.one("""
            SELECT u.id FROM um_user u JOIN um_binding b ON u.id=b.user_id
            WHERE u.account=? AND u.closed=false AND b.student_id=? FOR UPDATE
            """,account(form.get("account")),field(form,"studentId",32).toUpperCase(Locale.ROOT)).get("id")).longValue();
        require(!s.exists("SELECT id FROM um_application WHERE kind='RECOVERY' AND user_id=? AND status='APPROVED'",uid),
                "已有通过审核的申诉，请先完成换绑");
        long id=submit(uid,"RECOVERY",field(form,"realName",64),form.get("studentId"),material,next);
        String ticket=s.token();
        s.db.update("INSERT INTO um_ticket VALUES(?,?,?)",id,hash(ticket),after(Duration.ofDays(7)));
        return Map.of("applicationId",id,"ticket",ticket,"status","PENDING");
    }

    @GetMapping("/auth/recoveries/{id}")
    Object progress(@PathVariable long id, @RequestHeader("X-Recovery-Ticket") String ticket) {
        return s.one("""
            SELECT a.id,a.status,a.reason FROM um_application a JOIN um_ticket t ON a.id=t.application_id
            WHERE a.id=? AND t.digest=? AND t.expires>CURRENT_TIMESTAMP
            """,id,hash(ticket));
    }

    @PostMapping("/auth/recoveries/{id}/complete")
    void complete(@PathVariable long id, @RequestHeader("X-Recovery-Ticket") String ticket,
                  @RequestBody Map<String,String> body) {
        var row=s.one("""
            SELECT a.user_id,a.new_contact FROM um_application a JOIN um_ticket t ON a.id=t.application_id
            JOIN um_user u ON u.id=a.user_id WHERE a.id=? AND t.digest=? AND t.expires>CURRENT_TIMESTAMP
            AND a.status='APPROVED' AND u.closed=false FOR UPDATE
            """,id,hash(ticket));
        long uid=((Number)row.get("user_id")).longValue();
        String next=(String)row.get("new_contact");
        auth.verify(body,next,"RECOVER","");
        s.db.update("UPDATE um_user SET account=? WHERE id=?",next,uid);
        auth.changePassword(uid,body.get("newPassword"));
        s.db.update("UPDATE um_application SET status='COMPLETED' WHERE id=?",id);
        s.db.update("DELETE FROM um_ticket WHERE application_id=?",id);
    }

    private String kind(String path) {
        return "recoveries".equals(path)?"RECOVERY":"CAMPUS";
    }

    @GetMapping("/admin/{path:campus-verifications|recoveries}")
    Object queue(@RequestHeader("Authorization") String token, @PathVariable String path) {
        accounts.checkAdmin(accounts.current(token));
        if ("recoveries".equals(path)) expireTickets();
        return s.db.queryForList("SELECT "+SUMMARY+" FROM um_application WHERE kind=? AND status='PENDING' ORDER BY id LIMIT 100",kind(path));
    }

    @GetMapping("/admin/{path:campus-verifications|recoveries}/{id}")
    Object detail(@RequestHeader("Authorization") String token,@PathVariable String path,@PathVariable long id) {
        long actor=accounts.current(token);
        accounts.checkAdmin(actor);
        s.audit(actor,"READ_MATERIAL",id);
        var result=s.one("SELECT "+SUMMARY+",real_name,student_id,new_contact,material_id FROM um_application WHERE kind=? AND id=?",kind(path),id);
        result.put("evidence",s.db.queryForObject("SELECT content_bytes FROM um_material WHERE id=?",byte[].class,result.get("material_id")));
        if ("recoveries".equals(path))
            result.put("boundName",s.one("""
                SELECT a.real_name FROM um_binding b JOIN um_application a ON a.id=b.application_id WHERE b.user_id=?
                """,result.get("user_id")).get("real_name"));
        return result;
    }

    @PostMapping("/admin/{path:campus-verifications|recoveries}/{id}/decision")
    Object decide(@RequestHeader("Authorization") String token,@PathVariable String path,@PathVariable long id,
                  @RequestBody Map<String,String> body) {
        long actor=accounts.current(token);
        accounts.checkAdmin(actor);
        var app=s.one("SELECT user_id,student_id,status FROM um_application WHERE id=? AND kind=? FOR UPDATE",id,kind(path));
        long uid=((Number)app.get("user_id")).longValue();
        require(actor!=uid && "PENDING".equals(app.get("status")),"不能审核本人或已处理的申请");
        s.one("SELECT id FROM um_user WHERE id=? AND closed=false FOR UPDATE",uid);
        String decision=field(body,"decision",16);
        require(Set.of("APPROVED","REJECTED").contains(decision),"审核结果无效");
        String reason="REJECTED".equals(decision)?field(body,"reason",300):"";
        if ("campus-verifications".equals(path)) {
            if ("APPROVED".equals(decision))
                s.db.update("INSERT INTO um_binding VALUES(?,?,?)",app.get("student_id"),uid,id);
            s.db.update("UPDATE um_user SET campus=? WHERE id=?",decision,uid);
        } else if ("APPROVED".equals(decision)) {
            require(s.exists("SELECT application_id FROM um_ticket WHERE application_id=? AND expires>CURRENT_TIMESTAMP",id),"申请已过期");
            accounts.logoutAll(uid);
        }
        s.db.update("UPDATE um_application SET status=?,reason=?,reviewer=? WHERE id=?",decision,reason,actor,id);
        s.audit(actor,kind(path)+"_"+decision,id);
        return Map.of("status",decision);
    }
}
