package campus.trade;

import static campus.trade.Db.*;

import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import org.springframework.context.annotation.*;
import org.springframework.http.*;
import org.springframework.scheduling.annotation.*;
import org.springframework.stereotype.*;
import org.springframework.web.bind.annotation.*;

@Profile({"demo","campus"})
@RestController
@RequestMapping("/api/v1/demo")
class Demo implements Common {
  final Db db;
  @org.springframework.beans.factory.annotation.Autowired(required=false)
  CampusIdentity campus;
  @org.springframework.beans.factory.annotation.Autowired
  jakarta.servlet.http.HttpServletRequest request;
  final Map<String, Long> sessions = new ConcurrentHashMap<>();

  Demo(Db db) {
    this.db = db;
  }

  @GetMapping("/users")
  Object users() {
    if (campus!=null) throw new Fault(404,"统一账号模式已停用演示身份");
    return db.list("select * from demo_user");
  }

  @PostMapping("/login/{id}")
  Row login(@PathVariable long id) {
    if (campus!=null) throw new Fault(404,"请从用户中心登录");
    Row u = profile(id);
    String key = UUID.randomUUID().toString();
    sessions.put(key, id);
    u.put("token", key);
    u.put("admin", admin(id));
    u.put("demo", true);
    return u;
  }

  public long user(String token) {
    if (campus!=null) {
      var actor=campus.current(token);
      String path=request.getRequestURI();
      if (path.startsWith("/api/v1/admin/") && !actor.moderator())
        throw new Fault(403,"需要管理员权限");
      boolean write=!"GET".equals(request.getMethod());
      if (write && !actor.moderator()) {
        String action=actionFor(path);
        if (!actor.verified() || (action!=null && !actor.permissions().contains(action)))
          throw new Fault(403,"请先完成校园认证并检查功能权限");
      }
      request.setAttribute("campus.actor",actor);
      return actor.id();
    }
    Long u = sessions.get(token);
    if (u == null) throw new Fault(401, "请先登录");
    return u;
  }

  private static String actionFor(String path) {
    if (path.endsWith("/withdraw") && path.contains("/intents/")) return null;
    if (path.startsWith("/api/v1/items") || path.startsWith("/api/v1/intents/")
        || path.endsWith("/handover") || path.equals("/api/v1/trades/links")) return "SELL";
    if (path.contains("/conversations")) return "MESSAGE";
    // Order membership still governs cancellation and evidence after a feature restriction.
    if (path.contains("/cancellations") || path.contains("/return-") || path.endsWith("/disputes")
        || path.endsWith("/cleared") || path.endsWith("/files")) return null;
    return "BUY";
  }

  private CampusIdentity.Member member(long uid) {
    if (org.springframework.web.context.request.RequestContextHolder.getRequestAttributes()!=null
        && request.getAttribute("campus.actor") instanceof CampusIdentity.Member actor && actor.id()==uid)
      return actor;
    return campus.member(uid);
  }

  public boolean admin(long uid) {
    if (campus!=null) return member(uid).moderator();
    return db.one("select admin from demo_user where id=?", uid).is("admin", "1", "true");
  }

  public Row profile(long uid) {
    if (campus!=null) {
      var m=member(uid);
      return row("id",uid,"nickname",m.nickname(),"verified",m.verified());
    }
    return db.one("select id,nickname,1 verified from demo_user where id=?", uid);
  }

  public void files(long uid, Object refs) {
    if (!(refs instanceof List<?> a) || a.isEmpty()) throw new IllegalArgumentException();
    for (Object ref : a)
      permit(db.find("select ref from demo_file where owner=? and ref=?", uid, ref) != null);
  }

  public void audit(long item, int version) {
    notify(0, "审核版本" + version, item);
  }

  public void notify(long uid, String event, long ref) {
    db.update("insert into demo_event(recipient,event,ref) values(?,?,?)", uid, event, ref);
  }

  @PostMapping("/files")
  Row upload(
      @RequestHeader("Authorization") String auth,
      @RequestParam("file") org.springframework.web.multipart.MultipartFile f)
      throws Exception {
    long uid = user(auth);
    String ref = UUID.randomUUID().toString();
    String mime =
        java.net.URLConnection.guessContentTypeFromStream(
            new java.io.ByteArrayInputStream(f.getBytes()));
    if (!"image/png".equals(mime) && !"image/jpeg".equals(mime))
      throw new IllegalArgumentException();
    db.update("insert into demo_file values(?,?,?,?)", ref, uid, mime, f.getBytes());
    return row("ref", ref);
  }

  @GetMapping("/files/{ref}")
  ResponseEntity<byte[]> file(
      @PathVariable String ref, @RequestParam(defaultValue = "") String token,
      @RequestHeader(value = "Authorization", defaultValue = "") String auth) {
    Row f = db.one("select * from demo_file where ref=?", ref);
    if (db.find(
            "select itemId from item where JSON_CONTAINS(images,json_quote(?)) and"
                + " visibilityStatus='公开' and approvedVersion=contentVersion and deletedAt is null",
            ref)
        == null) {
      long u = user(campus==null && auth.isBlank() ? token : auth);
      permit(
          u == f.n("owner")
              || admin(u)
              || db.find("select complaintId from demo_complaint join trade using(tradeId)"
                  + " where ? in (sellerId,buyerId) and json_contains(json_extract(history,'$[*].images'),json_quote(?)) limit 1",
                  u, ref) != null
              || db.find(
                      "select tradeId from trade where ? in (sellerId,buyerId) and"
                          + " (json_contains(handoverImages,json_quote(?)) or"
                          + " json_contains(returnImages,json_quote(?)) or"
                          + " json_contains(itemSnapshot->'$.images',json_quote(?)))",
                      u,
                      ref,
                      ref,
                      ref)
                  != null);
    }
    return ResponseEntity.ok()
         .cacheControl(CacheControl.noStore())
          .contentType(MediaType.parseMediaType(f.s("mime")))
        .body((byte[]) f.get("bytes"));
  }
}
