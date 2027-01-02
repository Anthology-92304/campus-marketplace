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
  // Local file reservation/validation only. No remote call in the trade transaction.
  void validateEvidence(Row evidence);

  // Platform must atomically look up or create by key, including after a lost response.
  long openOnce(String key, long trade, Row application);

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

  public void validateEvidence(Row evidence) {
    checkReferences(0,evidence);
    for(Object ref : (List<?>)evidence.get("images"))
      check(d.find("select tradeId from trade_dispute_request where progress='待建案' and json_contains(application->'$.images',json_quote(?)) limit 1",ref)==null);
  }

  public long openOnce(String key, long trade, Row application) {
    return d.tx.execute(st -> {
      d.one("select disputeRequestId from trade_dispute_request where disputeRequestId=? and tradeId=? for update",key,trade);
      Row saved=d.find("select complaintId from demo_complaint where tradeId=? and kind='履约异议' and history->>'$[0].disputeRequestId'=?",trade,key);
      if(saved!=null) return saved.n("complaintId");
      return open(trade,null,"履约异议",application);
    });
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
