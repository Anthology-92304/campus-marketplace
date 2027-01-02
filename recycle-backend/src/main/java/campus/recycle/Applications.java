package campus.recycle;

import java.time.*;
import java.util.*;
import org.springframework.web.bind.annotation.*;
import static campus.recycle.Fault.check;
import campus.recycle.UserCenter.Actor;

@RestController
@RequestMapping("/api/v1/recycle")
class Applications {
    private final Store store;
    private final UserCenter users;
    private final Catalog catalog;

    Applications(Store store,UserCenter users,Catalog catalog) {
        this.store=store; this.users=users; this.catalog=catalog;
    }

    record Form(long categoryId,long servicePointId,String itemName,int quantity,String unit,int serviceMode,
                Catalog.Window preferredTime,String description) {}
    record Decision(String decision,LocalDate date,int slotId,String location,String note) {}
    record Handling(long appointmentId,String recordType,String note,Long actualCategoryId,Integer actualQuantity,
                    String actualUnit,OffsetDateTime actualHandoverTime) {}
    record Confirmation(long recordId) {}
    record Schedule(int slotId,OffsetDateTime start,OffsetDateTime end) {}
    record Job(long applicationId,long applicantId,Long handlerId,long servicePointId,long categoryId,
               String categoryName,String unit,String itemName,int quantity,String description,String status,
               LocalDate preferredDate,int preferredSlot,String preferredTime,String location,
               Long appointmentId,LocalDate date,Schedule scheduledTime,String scheduledLabel,String rejectionReason,
               Long recordId,String actualCategoryName,Integer actualQuantity,String actualUnit,
               OffsetDateTime actualHandoverTime,OffsetDateTime confirmTime,OffsetDateTime submitTime,OffsetDateTime recordTime) {}

    private Schedule schedule(LocalDate day,int slot) {
        var start=day.atTime(catalog.start(slot)).atZone(catalog.clock.getZone()).toOffsetDateTime();
        return new Schedule(slot,start,start.plusHours(1));
    }

    private String time(int slot) {
        var t=catalog.start(slot);
        return t+"–"+t.plusHours(1);
    }

    private List<Job> list(String filter,Object... args) {
        return store.db.query("""
            SELECT a.*,c.name category_name,c.unit,COALESCE(t.location,p.location) location,t.appointment_id,t.scheduled_date,t.slot_id,
                   h.record_id,h.actual_quantity,h.actual_unit,h.actual_handover_time,h.record_time,
                   ac.name actual_category_name,b.note rejection_reason
            FROM recycle_application a
            JOIN recycle_category c ON c.category_id=a.category_id
            JOIN recycle_service_point p ON p.service_point_id=a.service_point_id
            LEFT JOIN recycle_appointment t ON t.active_application=a.application_id
            LEFT JOIN recycle_handling_record h ON h.application_id=a.application_id AND h.record_type='实际交接'
            LEFT JOIN recycle_category ac ON ac.category_id=h.actual_category_id
            LEFT JOIN recycle_handling_record b ON b.application_id=a.application_id AND b.record_type='拒绝'
            WHERE """+" "+filter,(r,i)->{
            int slot=r.getInt("preferred_slot");
            Integer booked=r.getObject("slot_id",Integer.class);
            LocalDate day=r.getObject("scheduled_date",LocalDate.class);
            return new Job(r.getLong("application_id"),r.getLong("applicant_id"),r.getObject("handler_id",Long.class),
                r.getLong("service_point_id"),r.getLong("category_id"),r.getString("category_name"),r.getString("unit"),
                r.getString("item_name"),r.getInt("quantity"),r.getString("description"),r.getString("status"),
                r.getObject("preferred_date",LocalDate.class),slot,time(slot),r.getString("location"),
                r.getObject("appointment_id",Long.class),day,booked==null?null:schedule(day,booked),
                booked==null?null:time(booked),r.getString("rejection_reason"),r.getObject("record_id",Long.class),
                r.getString("actual_category_name"),r.getObject("actual_quantity",Integer.class),r.getString("actual_unit"),
                r.getObject("actual_handover_time",OffsetDateTime.class),r.getObject("confirm_time",OffsetDateTime.class),
                r.getObject("submit_time",OffsetDateTime.class),r.getObject("record_time",OffsetDateTime.class));
        },args);
    }

    private Job get(long id,boolean lock) {
        if (lock) store.db.queryForList("SELECT application_id FROM recycle_application WHERE application_id=? FOR UPDATE",id);
        var rows=list("a.application_id=?",id);
        check(!rows.isEmpty(),404,"申请不存在");
        return rows.get(0);
    }

    private static String required(String s,int max) {
        check(s!=null && !s.isBlank() && s.strip().length()<=max,400,"请填写有效内容（最多 "+max+" 字）");
        return s.strip();
    }

    private static void owner(Actor a,Job j) {
        check(j.applicantId()==a.id(),403,"只能操作本人申请");
    }

    private static void staff(Actor a,Job j) {
        a.staff(j.servicePointId());
        check(j.applicantId()!=a.id(),403,"不能办理自己的申请");
    }

    private static void state(Job j,String expected) {
        check(expected.equals(j.status()),409,"申请状态已变化，请刷新");
    }

    @GetMapping("/applications/mine")
    Reply mine(@RequestHeader("Authorization") String auth,@RequestParam(defaultValue="") String status,
               @RequestParam(defaultValue="1") int page,@RequestParam(defaultValue="30") int size) {
        var actor=users.current(auth);
        check(page>0 && size>=1 && size<=100,400,"分页参数错误");
        return Reply.ok(list("a.applicant_id=? AND (?='' OR a.status=?) ORDER BY a.application_id DESC LIMIT ? OFFSET ?",
            actor.id(),status,status,size,(long)(page-1)*size));
    }

    @GetMapping("/tasks")
    Reply tasks(@RequestHeader("Authorization") String auth,@RequestParam long servicePointId,
                @RequestParam(defaultValue="") String status,@RequestParam(defaultValue="1") int page,
                @RequestParam(defaultValue="30") int size) {
        var actor=users.current(auth);
        actor.staff(servicePointId);
        check(page>0 && size>=1 && size<=100,400,"分页参数错误");
        return Reply.ok(list("""
            a.service_point_id=? AND a.applicant_id<>? AND (a.status='待受理' OR a.handler_id=?)
            AND (?='' OR a.status=?) ORDER BY a.application_id DESC LIMIT ? OFFSET ?
            """,servicePointId,actor.id(),actor.id(),status,status,size,(long)(page-1)*size));
    }

    @GetMapping("/applications/{id}")
    Reply detail(@RequestHeader("Authorization") String auth,@PathVariable long id) {
        var actor=users.current(auth);
        Job job=get(id,false);
        if (job.applicantId()!=actor.id()) {
            staff(actor,job);
            check("待受理".equals(job.status()) || Objects.equals(job.handlerId(),actor.id()),403,"非本人任务");
        }
        return Reply.ok(job);
    }

    @PostMapping("/applications")
    Reply submit(@RequestHeader("Authorization") String auth,@RequestHeader("Idempotency-Key") String key,
                 @RequestBody Form form) {
        var a=users.current(auth);
        check(a.student(),403,"须通过校园认证并具有回收权限");
        return store.write(a.id(),"submit",key,form,()->{
            check(form.serviceMode()==1,400,"当前只支持送到固定回收点");
            var unit=catalog.unit(form.servicePointId(),form.categoryId());
            check(unit.equals(form.unit()) && form.quantity()>0 && form.quantity()<=9999,400,"数量或单位无效");
            int slot=catalog.preferred(form.preferredTime());
            String description=Objects.toString(form.description(),"").strip();
            check(description.length()<=500,400,"说明不能超过 500 字");
            var id=store.insert("application_id","""
                INSERT INTO recycle_application(applicant_id,category_id,service_point_id,item_name,quantity,
                  description,preferred_date,preferred_slot,status) VALUES(?,?,?,?,?,?,?,?,'待受理')
                """,a.id(),form.categoryId(),form.servicePointId(),required(form.itemName(),80),
                form.quantity(),description,form.preferredTime().start().toLocalDate(),slot);
            return get(id,false);
        });
    }

    @PostMapping("/applications/{id}/withdraw")
    Reply withdraw(@RequestHeader("Authorization") String auth,@RequestHeader("Idempotency-Key") String key,
                   @PathVariable long id) {
        var a=users.current(auth);
        owner(a,get(id,false));
        return store.write(a.id(),"withdraw/"+id,key,Map.of(),()->{
            state(get(id,true),"待受理");
            update(id,"已取消");
            return get(id,false);
        });
    }

    private void update(long id,String status) {
        store.db.update("UPDATE recycle_application SET status=? WHERE application_id=?",status,id);
    }

    private void book(long id,long actor,LocalDate date,int slot,String location) {
        store.db.update("""
            INSERT INTO recycle_appointment(application_id,operator_id,scheduled_date,slot_id,location,status)
            VALUES(?,?,?,?,?,'有效')
            """,id,actor,date,slot,location);
    }

    @PostMapping("/applications/{id}/decision")
    Reply decide(@RequestHeader("Authorization") String auth,@RequestHeader("Idempotency-Key") String key,
                 @PathVariable long id,@RequestBody Decision d) {
        var a=users.current(auth);
        staff(a,get(id,false));
        return store.write(a.id(),"decision/"+id,key,d,()->{
            Job job=get(id,true);
            state(job,"待受理");
            if ("拒绝".equals(d.decision())) {
                String reason=required(d.note(),500);
                store.db.update("""
                    INSERT INTO recycle_handling_record(application_id,operator_id,record_type,note) VALUES(?,?,'拒绝',?)
                    """,id,a.id(),reason);
                update(id,"已拒绝");
            } else {
                check("受理".equals(d.decision()),400,"请选择受理或拒绝");
                String location=catalog.reserve(job.servicePointId(),d.date(),d.slotId());
                check(location.equals(d.location()),400,"请使用服务点的交接地址");
                book(id,a.id(),d.date(),d.slotId(),location);
                store.db.update("UPDATE recycle_application SET status='已预约',handler_id=? WHERE application_id=?",a.id(),id);
            }
            return get(id,false);
        });
    }

    @PostMapping("/applications/{id}/records")
    Reply record(@RequestHeader("Authorization") String auth,@RequestHeader("Idempotency-Key") String key,
                 @PathVariable long id,@RequestBody Handling h) {
        var a=users.current(auth);
        var target=get(id,false);
        staff(a,target);
        check(Objects.equals(target.handlerId(),a.id()),403,"仅限当前经办人登记");
        return store.write(a.id(),"records/"+id,key,h,()->{
            Job job=get(id,true);
            check(Objects.equals(job.appointmentId(),h.appointmentId()),409,"预约已失效");
            if ("实际交接".equals(h.recordType())) {
                state(job,"回收中");
                check(h.actualCategoryId()!=null && h.actualQuantity()!=null && h.actualQuantity()>0
                    && h.actualQuantity()<=9999 && h.actualHandoverTime()!=null,400,"请核对实收信息");
                check(!h.actualHandoverTime().isBefore(job.submitTime())
                    && !h.actualHandoverTime().isAfter(OffsetDateTime.now(catalog.clock).plusSeconds(30)),
                    400,"交接时间不能早于申请或晚于当前时间，请核对设备时钟");
                check(catalog.unit(job.servicePointId(),h.actualCategoryId()).equals(h.actualUnit()),400,"实收单位错误");
                check(h.note()==null || h.note().length()<=500,400,"备注过长");
                store.db.update("""
                    INSERT INTO recycle_handling_record(application_id,operator_id,record_type,note,actual_category_id,
                       actual_quantity,actual_unit,actual_handover_time) VALUES(?,?,'实际交接',?,?,?,?,?)
                    """,id,a.id(),h.note(),h.actualCategoryId(),h.actualQuantity(),h.actualUnit(),h.actualHandoverTime());
                store.db.update("UPDATE recycle_appointment SET status='已履约' WHERE appointment_id=?",h.appointmentId());
                update(id,"待用户确认");
            } else {
                check(List.of("已预约","回收中").contains(job.status()),409,"当前状态不可登记");
                boolean progress="进度".equals(h.recordType());
                check(progress || "异常".equals(h.recordType()),400,"记录类型无效");
                String note=required(h.note(),500);
                if (progress && "已预约".equals(job.status())) {
                    check("开始交接".equals(note),400,"请先开始交接");
                    update(id,"回收中");
                } else if (progress) check(!"开始交接".equals(note),409,"交接已开始");
                store.db.update("INSERT INTO recycle_handling_record(application_id,operator_id,record_type,note) VALUES(?,?,?,?)",
                    id,a.id(),h.recordType(),note);
            }
            return get(id,false);
        });
    }

    @PostMapping("/applications/{id}/confirm")
    Reply confirm(@RequestHeader("Authorization") String auth,@RequestHeader("Idempotency-Key") String key,
                  @PathVariable long id,@RequestBody Confirmation c) {
        var a=users.current(auth);
        owner(a,get(id,false));
        return store.write(a.id(),"confirm/"+id,key,c,()->{
            Job job=get(id,true);
            check(Objects.equals(job.recordId(),c.recordId()),409,"请重新核对实收记录");
            if ("已完成".equals(job.status())) return job;
            state(job,"待用户确认");
            store.db.update("UPDATE recycle_application SET status='已完成',confirm_time=CURRENT_TIMESTAMP WHERE application_id=?",id);
            return get(id,false);
        });
    }
}
