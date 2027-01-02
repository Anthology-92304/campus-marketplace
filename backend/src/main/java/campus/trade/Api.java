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

@RestController
@RequestMapping("/api/v1")
class Api {
  @org.springframework.beans.factory.annotation.Autowired TradeReplay replay;
  @org.springframework.beans.factory.annotation.Autowired Db db;
  @org.springframework.beans.factory.annotation.Autowired Common c;
  @org.springframework.beans.factory.annotation.Autowired ItemService items;

  static Row ok(Object v) {
    return row("code", 0, "msg", "成功", "data", v);
  }

  @GetMapping("/items")
  Row search(@RequestParam Map<String, String> q) {
    return ok(items.search(0, "public", new Row(q)));
  }

  @GetMapping("/items/{id:[0-9]+}")
  Row item(@PathVariable long id) {
    return ok(items.detail(id));
  }

  @GetMapping("/items/{id}/seller")
  Row seller(@PathVariable long id) {
    return ok(items.detail(id).get("seller"));
  }

  @GetMapping("/items/{scope:mine|audit}")
  Row mine(
      @RequestHeader("Authorization") String a,
      @PathVariable String scope,
      @RequestParam Map<String, String> q) {
    return ok(items.search(c.user(a), scope, new Row(q)));
  }

  @RequestMapping(
      value = {"/items", "/items/{id}", "/items/{id}/{action:publish|withdraw|review}"},
      method = {RequestMethod.POST, RequestMethod.PATCH, RequestMethod.DELETE})
  Row edit(
      @RequestHeader("Authorization") String a,
      @RequestHeader("Idempotency-Key") String k,
      @PathVariable(required = false) Long id,
      @PathVariable(required = false) String action,
      @RequestBody Row b,
      jakarta.servlet.http.HttpServletRequest req) {
    long uid = c.user(a);
    String op = action != null ? action : req.getMethod().equals("DELETE") ? "delete" : "edit";
    check(
        id == null
            ? req.getMethod().equals("POST")
            : id > 0 && (action == null) != req.getMethod().equals("POST"));
    return ok(replay.run(uid, k, id==null?"new":op, id==null?0:id, b, () -> items.write(uid, id == null ? 0 : id, op, b)));
  }
}
