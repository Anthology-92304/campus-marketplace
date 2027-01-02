package campus.recycle;

import java.time.*;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;
import static campus.recycle.Fault.check;

@RestController
@RequestMapping("/api/v1/recycle")
class Catalog {
    record Category(long categoryId,String name,String unit,String requirements) {}
    record Point(long servicePointId,String name,String location,int serviceMode,int capacity) {}
    record Slot(int slotId,LocalTime start,LocalTime end,int remaining) {}
    record Window(OffsetDateTime start,OffsetDateTime end) {}

    static final List<Integer> HOURS=List.of(9,10,14,15);
    final Clock clock;
    private final JdbcTemplate db;

    Catalog(Clock clock,JdbcTemplate db) { this.clock=clock; this.db=db; }

    @GetMapping("/categories")
    Reply categories(@RequestParam(defaultValue="") String keyword) {
        return Reply.ok(db.query("SELECT * FROM recycle_category WHERE name LIKE ? ORDER BY category_id",
            (r,i)->new Category(r.getLong("category_id"),r.getString("name"),r.getString("unit"),r.getString("requirements")),
            "%"+keyword.trim()+"%"));
    }

    @GetMapping("/points")
    Reply points(@RequestParam(required=false) Long categoryId) {
        return Reply.ok(db.query("""
            SELECT * FROM recycle_service_point p WHERE enabled AND
            (? IS NULL OR EXISTS(SELECT 1 FROM recycle_point_category c
              WHERE c.service_point_id=p.service_point_id AND c.category_id=?))
            ORDER BY service_point_id
            """,(r,i)->new Point(r.getLong("service_point_id"),r.getString("name"),r.getString("location"),1,r.getInt("capacity")),
            categoryId,categoryId));
    }

    String unit(long point,long category) {
        var units=db.queryForList("""
            SELECT c.unit FROM recycle_point_category pc JOIN recycle_category c ON c.category_id=pc.category_id
            JOIN recycle_service_point p ON p.service_point_id=pc.service_point_id
            WHERE p.enabled AND p.service_point_id=? AND c.category_id=?
            """,String.class,point,category);
        check(!units.isEmpty(),400,"该服务点不接收此分类");
        return units.get(0);
    }

    Point point(long id,boolean lock) {
        var points=db.query("SELECT * FROM recycle_service_point WHERE enabled AND service_point_id=?"+(lock?" FOR UPDATE":""),
            (r,i)->new Point(id,r.getString("name"),r.getString("location"),1,r.getInt("capacity")),id);
        check(!points.isEmpty(),404,"服务点不可用");
        return points.get(0);
    }

    LocalDate today() { return LocalDate.now(clock); }

    LocalTime start(int slot) {
        check(slot>=1 && slot<=HOURS.size(),400,"请选择有效时段");
        return LocalTime.of(HOURS.get(slot-1),0);
    }

    int preferred(Window w) {
        check(w!=null && w.start()!=null && w.end()!=null,400,"请选择期望时段");
        int slot=HOURS.indexOf(w.start().getHour())+1;
        check(w.start().getOffset().equals(ZoneOffset.ofHours(8)) && w.start().plusHours(1).equals(w.end())
            && w.start().toLocalTime().equals(start(slot)) && w.start().isAfter(OffsetDateTime.now(clock)),400,"期望时段无效或已过期");
        return slot;
    }

    private Slot slot(Point p,LocalDate date,int id) {
        LocalTime time=start(id);
        int used=db.queryForObject("""
            SELECT COUNT(*) FROM recycle_appointment t JOIN recycle_application a ON a.application_id=t.application_id
            WHERE a.service_point_id=? AND t.scheduled_date=? AND t.slot_id=? AND t.status IN ('有效','已履约')
            """,Integer.class,p.servicePointId(),date,id);
        int free=date.atTime(time).isAfter(LocalDateTime.now(clock)) ? Math.max(0,p.capacity()-used) : 0;
        return new Slot(id,time,time.plusHours(1),free);
    }

    @GetMapping("/points/{id}/slots")
    Reply slots(@PathVariable long id,@RequestParam long categoryId,@RequestParam LocalDate date) {
        var p=point(id,false);
        unit(id,categoryId);
        var slots=new ArrayList<Slot>();
        for (int i=1;i<=HOURS.size();i++) slots.add(slot(p,date,i));
        return Reply.ok(Map.of("servicePointId",id,"slots",slots));
    }

    // All reservations at a point are serialized in the same transaction as the decision.
    String reserve(long point,LocalDate date,int slot) {
        check(date!=null,400,"请选择预约日期");
        var p=point(point,true);
        check(slot(p,date,slot).remaining()>0,409,"时段已满或已过期，请另选时段");
        return p.location();
    }
}
