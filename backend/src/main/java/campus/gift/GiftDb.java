package campus.gift;

import static campus.gift.Api.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.*;
import java.time.*;
import java.util.*;
import java.util.function.LongConsumer;
import java.util.function.LongFunction;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

@Component
class GiftDb {

  final JdbcTemplate sql;
  final TransactionTemplate tx;
  final HttpServletRequest request;
  final ObjectMapper json;
  private static final java.util.regex.Pattern SNAKE = java.util.regex.Pattern.compile("_([a-z])");
  static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");

  GiftDb(JdbcTemplate sql, TransactionTemplate tx, HttpServletRequest request, ObjectMapper json) {
    this.sql = sql;
    this.tx = tx;
    this.request = request;
    this.json = json;
  }

  static String hash(String input) {
    try {
      return HexFormat.of()
        .formatHex(MessageDigest.getInstance("SHA-256").digest(input.getBytes(StandardCharsets.UTF_8)));
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }

  @org.springframework.beans.factory.annotation.Autowired(required=false)
  CampusIdentity campus;

  // For the integrated profile the account table is a display and queue projection only.
  private long authenticated(String bearer) {
    var member=campus.current(bearer);
    long id=member.id();
    if (count("select count(*) from gift_account where id=?",id)==0) {
      sql.update("""
          insert into gift_account(id,nickname,eligible,moderator) values(?,?,?,?)
          on duplicate key update nickname=?
          """,id,member.nickname(),member.eligible(),member.moderator(),member.nickname());
    }
    sync(member);
    request.setAttribute("campus.actor",id);
    request.setAttribute("campus.member",member);
    return id;
  }

  void sync(CampusIdentity.Member member) {
    boolean enabled=member.eligible();
    sql.update("""
        update gift_account set nickname=?,eligible=?,moderator=?
        where id=? and (nickname<>? or eligible<>? or moderator<>?)
        """,member.nickname(),enabled,member.moderator(),member.id(),member.nickname(),enabled,member.moderator());
  }

  long user() {
    if (campus!=null) {
      Object actor=request.getAttribute("campus.actor");
      return actor==null?authenticated(request.getHeader("Authorization")):(Long)actor;
    }
    String bearer = request.getHeader("Authorization");
    require(bearer != null && bearer.startsWith("Bearer "), 401, "请先登录");
    List<Long> ids = sql.queryForList(
      "select user_id from gift_session where token_hash=? and expires_at>current_timestamp",
      Long.class,
      hash(bearer.substring(7))
    );
    require(!ids.isEmpty(), 401, "登录已失效");
    return ids.get(0);
  }

  long insert(String query, Object... params) {
    var holder = new GeneratedKeyHolder();
    sql.update(
      c -> {
        var statement = c.prepareStatement(query, Statement.RETURN_GENERATED_KEYS);
        for (int i = 0; i < params.length; i++) statement.setObject(i + 1, params[i]);
        return statement;
      },
      holder
    );
    return holder
      .getKeyList()
      .get(0)
      .values()
      .stream()
      .map(Number.class::cast)
      .findFirst()
      .orElseThrow()
      .longValue();
  }

  List<Map<String, Object>> rows(String query, Object... args) {
    return sql.query(
      query,
      (rs, n) -> {
        Map<String, Object> row = new LinkedHashMap<>();
        for (int i = 1; i <= rs.getMetaData().getColumnCount(); i++) {
          String name = rs.getMetaData().getColumnLabel(i).toLowerCase(Locale.ROOT);
          name = SNAKE.matcher(name).replaceAll(m -> m.group(1).toUpperCase(Locale.ROOT));
          Object value = rs.getObject(i);
          if (value instanceof Timestamp) value = rs.getObject(i, LocalDateTime.class);
          if (value instanceof LocalDateTime date) value = date.atZone(ZONE).toOffsetDateTime().toString();
          if (name.equals("images")) value = List.of(value.toString().split(","));
          row.put(name, value);
        }
        return row;
      },
      args
    );
  }

  Map<String, Object> one(String query, Object... args) {
    var records = rows(query, args);
    require(!records.isEmpty(), 404, "记录不存在或不可见");
    return records.get(0);
  }

  int count(String query, Object... args) {
    return sql.queryForObject(query, Integer.class, args);
  }

  Object page(String query, int page, int size, Object... args) {
    require(page >= 1 && size >= 1 && size <= 50, 400, "分页范围无效");
    long offset = (page - 1L) * size;
    int total = count("select count(*) from (" + query + ") results", args);
    return ok(Map.of("total", total, "items", rows(query + " limit " + size + " offset " + offset, args)));
  }

  void checkWriteAccess(long actor, String op, boolean lock) {
    boolean review = op.startsWith("review/");
    String message = review ? "无审核权限" : "请先完成校园认证并检查账号权限";
    if (campus != null && request.getAttribute("campus.member") instanceof CampusIdentity.Member member) {
      require(review ? member.moderator() : member.eligible(), 403, message);
    }
    String query = review ? "select moderator from gift_account where id=?"
                          : "select eligible from gift_account where id=?";
    Boolean allowed = sql.queryForObject(query + (lock ? " for update" : ""), Boolean.class, actor);
    require(Boolean.TRUE.equals(allowed), 403, message);
  }

  boolean hasRequest(long actor, String op) {
    return count("select count(*) from gift_request where actor=? and op=? and request_key=?",
      actor, op, request.getHeader("Idempotency-Key")) > 0;
  }

  // Serialize retries on the actor row. Persist the result in the same transaction as the mutation.
  Object write(String op, Object command, LongFunction<Object> change) {
    return write(op, command, actor -> {}, change);
  }

  Object write(String op, Object command, LongConsumer checkReplay, LongFunction<Object> change) {
    request.setAttribute(GiftRequestLog.OPERATION, "save/null".equals(op) ? "publish" : op);
    long actor = user();
    String key = request.getHeader("Idempotency-Key");
    require(key != null && key.matches("[A-Za-z0-9_-]{1,80}"), 400, "缺少有效的请求键");
    return tx.execute(status -> {
      checkWriteAccess(actor, op, true);
      var prior = rows(
        "select fingerprint,result from gift_request where actor=? and op=? and request_key=?",
        actor,
        op,
        key
      );
      try {
        String digest = hash(json.writeValueAsString(command));
        if (!prior.isEmpty()) {
          checkReplay.accept(actor);
          require(digest.equals(prior.get(0).get("fingerprint")), 409, "请求键已用于其他内容");
          return ok(json.readTree(prior.get(0).get("result").toString()));
        }
        Object result = change.apply(actor);
        sql.update(
          "insert into gift_request(actor,op,request_key,fingerprint,result) values(?,?,?,?,?)",
          actor,
          op,
          key,
          digest,
          json.writeValueAsString(result)
        );
        return ok(result);
      } catch (java.io.IOException e) {
        throw new IllegalStateException(e);
      }
    });
  }

  void notify(long recipient, long listing, String body) {
    sql.update("insert into gift_notice(recipient,listing_id,body) values(?,?,?)", recipient, listing, body);
  }
}
