package campus.trade;

import static campus.trade.Db.*;

import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import org.springframework.context.annotation.*;
import org.springframework.http.*;
import org.springframework.scheduling.annotation.*;
import org.springframework.stereotype.*;
import org.springframework.web.bind.annotation.*;

@Service
class ItemService {
  final Db db;
  final Common common;

  ItemService(Db db, Common c) {
    this.db = db;
    common = c;
  }

  static final String PUBLIC =
      "i.deletedAt is null and i.visibilityStatus='公开' and i.approvedVersion=i.contentVersion and"
          + " s.saleStatus='在售'";
  static final String SELECT =
      "select i.*,s.listingId,s.listedPrice originalPrice,s.`condition`"
          + " conditionLevel,s.acceptanceMode orderAcceptanceMode,s.saleStatus from item i join"
          + " sale_listing s using(itemId) where ";

  Row view(Row r) {
    r.put("images", mapper.convertValue(read(r.s("images")), List.class));
    r.put("seller", common.profile(r.n("sellerId")));
    return r;
  }

  static Object read(String s) {
    try {
      return mapper.readValue(s, Object.class);
    } catch (Exception e) {
      throw new IllegalArgumentException();
    }
  }

  Row detail(long id) {
    return view(db.one(SELECT + PUBLIC + " and i.itemId=?", id));
  }

  Row search(long u, String mode, Row q) {
    String where = PUBLIC;
    List<Object> args = new ArrayList<>();
    if (mode.equals("mine")) {
      where = "i.deletedAt is null and sellerId=?";
      args.add(u);
    }
    if (mode.equals("audit")) {
      permit(common.admin(u));
      where = "i.deletedAt is null and visibilityStatus='待审核'";
    }
    if (!q.s("keyword").isBlank()) {
      where += " and instr(concat(i.name,' ',i.description),?)>0";
      args.add(q.s("keyword"));
    }
    for (String k : List.of("category", "conditionLevel", "minPrice", "maxPrice")) {
      if (!q.s(k).isBlank()) {
        where +=
            " and "
                + switch (k) {
                  case "category" -> "category=?";
                  case "conditionLevel" -> "s.`condition`=?";
                  case "minPrice" -> "listedPrice>=?";
                  default -> "listedPrice<=?";
                };
        args.add(k.endsWith("Price") ? new BigDecimal(q.s(k)) : q.s(k));
      }
    }
    if (!q.s("minPrice").isBlank()
        && !q.s("maxPrice").isBlank()
        && new BigDecimal(q.s("minPrice")).compareTo(new BigDecimal(q.s("maxPrice"))) > 0)
      throw new IllegalArgumentException();
    int size = Integer.parseInt(q.getOrDefault("size", "20").toString()),
        page = Integer.parseInt(q.getOrDefault("page", "1").toString());
    if (size < 1 || size > 100 || page < 1) throw new IllegalArgumentException();
    String order =
        switch (q.s("sort")) {
          case "asc" -> "listedPrice asc,";
          case "desc" -> "listedPrice desc,";
          default -> "";
        };
    return row(
        "total",
        db.one(
                "select count(*) total from item i join sale_listing s using(itemId) where "
                    + where,
                args.toArray())
            .get("total"),
        "items",
        db
            .list(
                SELECT
                    + where
                    + " order by "
                    + order
                    + "publishTime desc,itemId desc limit "
                    + size
                    + " offset "
                    + (page - 1L) * size,
                args.toArray())
            .stream()
            .map(this::view)
            .toList());
  }

  Row write(long u, long id, String action, Row b) {
    boolean fresh = id == 0;
    if (fresh) id = id();
    else {
      Row s = db.lock(id),
          i = db.one("select * from item where itemId=? and deletedAt is null for update", id);
      if (action.equals("review")) permit(common.admin(u));
      else permit(i.n("sellerId") == u);
      check(i.n("contentVersion") == b.n("contentVersion") && s.is("saleStatus", "在售"));
      // A seller cannot turn a platform restriction into a publishable withdrawal.
      check(i.is("visibilityStatus","公开","待审核","已下架","审核未通过"));
      switch (action) {
        case "withdraw", "delete" -> {
          db.update(
              "update item set visibilityStatus='已下架'"
                  + (action.equals("delete") ? ",deletedAt=now()" : "")
                  + " where itemId=?",
              id);
          db.j.update(
              "update purchase_intent set status='已关闭' where listingId=? and status in"
                  + " ('待处理','协商中')",
              s.n("listingId"));
          return row("itemId", id);
        }
        case "review" -> {
          boolean pass = Boolean.TRUE.equals(b.get("approve"));
          if (!i.is("visibilityStatus", "待审核")) {
            // The local demo has no public audit store. Only use an attributable receipt.
            check(i.is("visibilityStatus",pass ? "公开" : "审核未通过"));
            Row prior=db.find("select response from request_replay where actor=? and fingerprint=?"
                +" and response->>'$.scope'=? limit 1",u,hash(canonical(b)),"review/"+id);
            check(prior!=null);
            return prior.sub("response").sub("value");
          }
          db.update(
              "update item set visibilityStatus=?,approvedVersion=? where itemId=?",
              pass ? "公开" : "审核未通过",
              pass ? i.n("contentVersion") : null,
              id);
          common.notify(i.n("sellerId"), "审核结果", id);
          return row("itemId", id);
        }
        case "publish" -> {
          db.update(
              "update item set visibilityStatus='公开' where itemId=? and visibilityStatus='已下架' and"
                  + " approvedVersion=contentVersion",
              id);
          return row("itemId", id);
        }
        case "edit" -> {
          Row old = view(db.one(SELECT + "i.itemId=?", id));
          old.putAll(b);
          b = old;
        }
        default -> throw new IllegalArgumentException();
      }
    }
    common.files(u, b.get("images"));
    check(b.is("orderAcceptanceMode", "自主选择", "排队接单"));
    Object[] fields = {
      b.need("name"), b.need("category"), b.need("description"), json(b.get("images")), id
    };
    if (fresh) {
      db.update(
          "insert into"
              + " item(name,category,description,images,itemId,sellerId,publishTime,contentVersion,visibilityStatus)"
              + " values(?,?,?,?,?,?,?,1,'待审核')",
          fields[0],
          fields[1],
          fields[2],
          fields[3],
          id,
          u,
          db.now());
      db.update(
          "insert into sale_listing values(?,?,?,?,?,'在售',null,null)",
          id(),
          id,
          b.price("originalPrice"),
          b.need("conditionLevel"),
          b.need("orderAcceptanceMode"));
    } else {
      db.update(
          "update item set"
              + " name=?,category=?,description=?,images=?,contentVersion=contentVersion+1,visibilityStatus='待审核'"
              + " where itemId=?",
          fields);
      db.update(
          "update sale_listing set listedPrice=?,`condition`=?,acceptanceMode=? where itemId=?",
          b.price("originalPrice"),
          b.need("conditionLevel"),
          b.need("orderAcceptanceMode"),
          id);
    }
    Row result =
        db.one(
            "select itemId,listingId,contentVersion,visibilityStatus from item join sale_listing"
                + " using(itemId) where itemId=?",
            id);
    common.audit(id, (int) result.n("contentVersion"));
    return result;
  }
}
