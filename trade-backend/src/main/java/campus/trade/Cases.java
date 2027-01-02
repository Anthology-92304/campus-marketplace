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

interface Cases {
  Row current(long id, String kind);

  long open(long id, Long request, String kind, Row evidence);

  void append(long cid, Long request, String state, Row event);
}

@Component
@Profile({"demo","campus"})
class DemoCases implements Cases {
  final Db d;

  DemoCases(Db db) {
    d = db;
  }

  public Row current(long id, String kind) {
    return d.find(
        "select * from demo_complaint where tradeId=? and kind=? order by complaintId desc limit 1",
        id,
        kind);
  }

  // Serialize claims for an attachment even when two different trades are locked.
  private void checkReferences(long cid, Row event) {
    if (!(event.get("images") instanceof java.util.List<?> refs)) return;
    for (String ref : refs.stream().map(Object::toString).distinct().sorted().toList()) {
      d.one("select ref from demo_file where ref=? for update", ref);
      check(
          d.find(
                  "select complaintId from demo_complaint where complaintId<>? and"
                      + " json_contains(json_extract(history,'$[*].images'),json_quote(?)) limit 1",
                  cid,
                  ref)
              == null);
    }
  }

  public long open(long id, Long request, String kind, Row evidence) {
    Row current = current(id, kind);
    long cid = current == null ? id() : Math.max(id(), current.n("complaintId") + 1);
    checkReferences(cid, evidence);
    d.update(
        "insert into demo_complaint values(?,?,?,?,'待核实',json_array(cast(? as json)))",
        cid,
        id,
        request,
        kind,
        json(evidence));
    return cid;
  }

  public void append(long cid, Long request, String status, Row event) {
    checkReferences(cid, event);
    d.update(
        "update demo_complaint set"
            + " requestId=?,status=?,history=json_array_append(history,'$',cast(? as json)) where"
            + " complaintId=?",
        request,
        status,
        json(event),
        cid);
  }
}
