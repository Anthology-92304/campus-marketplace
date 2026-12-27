package campus.gift;

import static campus.gift.Api.*;
import static campus.gift.GiftController.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.util.*;
import java.time.LocalDateTime;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1")
class ClaimController {
    final GiftDb db;
    ClaimController(GiftDb db) { this.db=db; }

    record Claim(@Positive long listingId,@Size(max=150) String reason) {}

    @PostMapping("/claims")
    Object submit(@RequestBody @Valid Claim claim) {
        var received=LocalDateTime.now(GiftDb.ZONE).truncatedTo(java.time.temporal.ChronoUnit.MILLIS);
        long id=claim.listingId();
        return db.write("claim/"+id,claim,actor->{
            var gift=lock(db,id);
            long seller=(long)gift.get("sellerId");
            require(actor!=seller,403,"不能领取自己发布的物品");
            require(db.count("select count(*)"+JOIN+"where g.listing_id=? and "+OPEN,id)==1,409,"已停止申请");
            require(db.count("select count(*) from claim_application where listing_id=? and applicant_id=?",id,actor)==0,
                409,"同一赠品只能申请一次");
            long application=db.insert("insert into claim_application(listing_id,applicant_id,reason,submit_time) values(?,?,?,?)",
                id,actor,claim.reason(),received);
            db.notify(seller,id,"《"+gift.get("name")+"》收到新的领取申请");
            return db.one("select application_id,submit_time,status from claim_application where application_id=?",application);
        });
    }

    @GetMapping("/claims/mine")
    Object mine(@RequestParam(defaultValue="") String status,@RequestParam(defaultValue="1") int page,
                @RequestParam(defaultValue="12") int size) {
        return db.page("select c.*,i.name,i.images,h.handover_id"+JOIN+
            "join claim_application c on c.listing_id=g.listing_id left join gift_handover h on h.application_id=c.application_id "+
            "where c.applicant_id=? and (?='' or c.status=?) order by c.submit_time desc,c.application_id desc",
            page,size,db.user(),status,status);
    }

    @PostMapping("/claims/{id}/withdraw")
    Object withdraw(@PathVariable long id) {
        return db.write("withdraw/"+id,id,actor->{
            var c=db.one("select listing_id,applicant_id from claim_application where application_id=?",id);
            require(c.get("applicantId").equals(actor),403,"只能撤回自己的申请");
            lock(db,(long)c.get("listingId"));
            require(db.sql.update("update claim_application set status='已撤回' where application_id=? and status='待处理'",id)==1,
                409,"该申请已处理，获选后请进入交接页面");
            return Map.of("applicationId",id,"status","已撤回");
        });
    }

    @GetMapping("/gifts/{id}/claims")
    Object queue(@PathVariable long id,@RequestParam(defaultValue="1") int page,@RequestParam(defaultValue="12") int size) {
        require(db.count("select count(*)"+JOIN+"where g.listing_id=? and i.seller_id=?",id,db.user())==1,403,"仅赠送者可查看");
        return db.page("select c.application_id,c.reason,c.submit_time,c.status,a.nickname,a.eligible "+
            "from claim_application c join gift_account a on a.id=c.applicant_id where c.listing_id=? "+
            "order by c.submit_time,c.application_id",page,size,id);
    }
}
