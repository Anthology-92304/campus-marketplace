package campus.trade;

import static campus.trade.Db.*;

import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import org.springframework.context.annotation.*;
import org.springframework.http.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.*;
import org.springframework.stereotype.*;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.bind.annotation.*;

class Row extends LinkedHashMap<String, Object> {
  Row() {}

  Row(Map<String, ?> m) {
    super(m);
  }

  String s(String k) {
    return Objects.toString(get(k), "");
  }

  String need(String k) {
    String v = s(k).strip();
    if (v.isEmpty()) throw new IllegalArgumentException(k);
    return v;
  }

  long n(String k) {
    return Long.parseLong(need(k));
  }

  boolean is(String k, String... values) {
    return Arrays.asList(values).contains(s(k));
  }

  Row sub(String k) {
    return get(k) instanceof Map<?, ?> ? parse(json(get(k))) : parse(s(k));
  }

  BigDecimal price(String k) {
    BigDecimal p = new BigDecimal(need(k)).setScale(2);
    if (p.signum() <= 0 || p.precision() > 12) throw new IllegalArgumentException(k);
    return p;
  }

  LocalDateTime time(String k) {
    Object v = get(k);
    return v instanceof LocalDateTime l
        ? l
        : v instanceof java.sql.Timestamp t
            ? t.toLocalDateTime()
            : OffsetDateTime.parse(need(k)).atZoneSameInstant(ZONE).toLocalDateTime();
  }
}

@Component
class Db {
  static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
  final JdbcTemplate j;
  final TransactionTemplate tx;
  final Clock clock;

  Db(JdbcTemplate j, TransactionTemplate tx, Clock c) {
    this.j = j;
    this.tx = tx;
    clock = c;
  }

  LocalDateTime now() {
    return LocalDateTime.now(clock.withZone(ZONE))
        .truncatedTo(java.time.temporal.ChronoUnit.MICROS);
  }

  static final com.fasterxml.jackson.databind.ObjectMapper mapper =
      new com.fasterxml.jackson.databind.ObjectMapper()
          .findAndRegisterModules()
          .disable(com.fasterxml.jackson.databind.SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);

  static String json(Object v) {
    try {
      return mapper.writeValueAsString(v);
    } catch (Exception e) {
      throw new IllegalArgumentException(e);
    }
  }

  static Row parse(String s) {
    try {
      return s.isBlank() ? new Row() : mapper.readValue(s, Row.class);
    } catch (Exception e) {
      throw new IllegalArgumentException(e);
    }
  }

  static Row row(Object... a) {
    Row r = new Row();
    for (int i = 0; i < a.length; i += 2) r.put(a[i].toString(), a[i + 1]);
    return r;
  }

  static long id() {
    return ThreadLocalRandom.current().nextLong(1, 9007199254740991L);
  }

  static void check(boolean ok) {
    if (!ok) throw new Fault(409, "当前状态不允许此操作");
  }

  static void permit(boolean ok) {
    if (!ok) throw new Fault(403, "无权操作");
  }

  static String hash(String s) {
    try {
      return HexFormat.of()
          .formatHex(
              java.security.MessageDigest.getInstance("SHA-256")
                  .digest(s.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }

  List<Row> list(String sql, Object... args) {
    return j.queryForList(sql, args).stream().map(Row::new).toList();
  }

  Row find(String sql, Object... args) {
    var l = list(sql, args);
    return l.isEmpty() ? null : l.get(0);
  }

  Row one(String sql, Object... args) {
    var r = find(sql, args);
    if (r == null) throw new Fault(404, "记录不存在");
    return r;
  }

  void update(String sql, Object... args) {
    check(j.update(sql, args) == 1);
  }

  Row lock(long item) {
    return one("select * from sale_listing where itemId=? for update", item);
  }

  Row order(long trade) {
    // Locate without locks. Acquire sales ownership before trade, then current-read dependent rows.
    long l = one("select listingId from trade where tradeId=?", trade).n("listingId");
    one("select * from sale_listing where listingId=? for update", l);
    list(
        "select intentId from purchase_intent where listingId=? and status in ('待处理','协商中') for"
            + " update",
        l);
    return one("select * from trade where tradeId=? for update", trade);
  }

  Row payment(long trade) {
    return find("select * from pending_payment where tradeId=? for update", trade);
  }

  Row request(long trade) {
    return find(
        "select * from trade_cancellation where tradeId=? order by submitTime desc,requestId desc"
            + " limit 1 for update",
        trade);
  }

  void member(Row r, long uid) {
    permit(r.n("buyerId") == uid || r.n("sellerId") == uid);
  }

  // Calls from transactional services and tests use the same scoped journal.
  Row write(long actor, String key, String path, Row body, java.util.function.Supplier<Row> work) {
    return replay(actor,key,path,body,()->{},work,false);
  }

  private static final com.fasterxml.jackson.databind.ObjectMapper ordered =
      mapper.copy().enable(com.fasterxml.jackson.databind.SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS);

  static String canonical(Row body) {
    try {
      return ordered.writeValueAsString(body);
    } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
      throw new IllegalArgumentException(e);
    }
  }

  static String prefix(String key) {
    if(key==null || key.isBlank() || key.length()>128) throw new IllegalArgumentException();
    return hash(key);
  }

  // The existing 128-character token holds two fixed length digests. No schema change.
  Row replay(long actor,String key,String scope,Row body,Runnable access,
             java.util.function.Supplier<Row> work,boolean external) {
    String token=prefix(key)+hash(scope);
    String fp=hash(canonical(body));
    Row saved=tx.execute(st->{
      access.run();
      j.update("insert into request_replay(actor,token,fingerprint) values(?,?,?) on duplicate key update actor=actor",
          actor,token,fp);
      Row r=one("select * from request_replay where actor=? and token=? for update",actor,token);
      check(fp.equals(r.s("fingerprint")));
      if(r.get("response")!=null) return r.sub("response").sub("value");
      return external ? null : save(actor,token,scope,work.get());
    });
    if(saved!=null) return saved;
    // Channel calls stay outside the transaction. Existing business keys serialize recovery.
    Row value=work.get();
    return tx.execute(st->{
      access.run();
      Row prior=one("select response from request_replay where actor=? and token=? for update",actor,token);
      return prior.get("response")==null ? save(actor,token,scope,value) : prior.sub("response").sub("value");
    });
  }

  private Row save(long actor,String token,String scope,Row value) {
    update("update request_replay set response=? where actor=? and token=?",
        json(row("scope",scope,"value",value)),actor,token);
    return value;
  }
}

class Fault extends RuntimeException {
  int status;

  Fault(int s, String m) {
    super(m);
    status = s;
  }
}
