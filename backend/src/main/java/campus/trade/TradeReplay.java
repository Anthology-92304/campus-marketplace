package campus.trade;

import static campus.trade.Db.*;
import java.util.function.Supplier;
import org.springframework.stereotype.Component;

@Component
class TradeReplay {
  private final Db db;
  private final Common common;

  TradeReplay(Db db, Common common) {
    this.db=db;
    this.common=common;
  }

  // Only stable access rules belong here. Sale, payment and inspection states may have advanced.
  private void authorize(long user,String scope) {
    String[] parts=scope.split("/");
    String op=parts[0];
    long id=Long.parseLong(parts[1]);
    switch(op) {
      case "new" -> { return; }
      case "review", "decision" -> permit(common.admin(user));
      case "publish","edit","withdraw","delete" ->
          permit(db.one("select sellerId from item where itemId=?",id).n("sellerId")==user);
      case "intents","conversations" ->
          permit(db.one("select sellerId from item where itemId=?",id).n("sellerId")!=user);
      case "accept","reject","withdrawIntent" ->
          permit(db.one("select * from purchase_intent where intentId=?",id)
              .n(op.equals("withdrawIntent")?"buyerId":"sellerId")==user);
      case "messages","confirm","links","offline" -> {
        Row chat=db.one("select * from conversation where conversationId=? and conversationType='交易'",id);
        db.member(chat,user);
        if(op.equals("links") || scope.endsWith("/plan")) permit(user==chat.n("sellerId"));
        if(op.equals("confirm") || op.equals("offline")) permit(user==chat.n("buyerId"));
      }
      case "reply" -> {
        Row q=db.one("select * from trade_cancellation where requestId=?",id);
        db.member(trade(q.n("tradeId")),user);
        permit(q.sub("applicant").n("userId")!=user);
      }
      case "handover","cleared","return-confirmation" -> permit(trade(id).n("sellerId")==user);
      case "payments","receipt","return-proof" -> permit(trade(id).n("buyerId")==user);
      case "cancellations","disputes" -> {
        Row order=trade(id);
        db.member(order,user);
        if(scope.endsWith("/提交异议") || scope.endsWith("/退货核实") || scope.endsWith("/申请复核"))
          permit(order.n("buyerId")==user);
      }
      default -> throw new Fault(403,"无权读取操作结果");
    }
  }

  private Row trade(long id) {
    return db.one("select buyerId,sellerId from trade where tradeId=?",id);
  }

  private String scope(String op,long target,Row body) {
    String scope=op+"/"+target;
    if(op.equals("decision") || op.equals("disputes")) {
      String action=body.need("operation");
      if (action.contains("/")) throw new IllegalArgumentException();
      scope+="/"+(body.containsKey("complaintId") && body.get("complaintId")!=null ? body.n("complaintId") : 0)+"/"+action;
    }
    if(op.equals("messages") && body.is("type","plan")) scope+="/plan";
    if(java.util.Set.of("return-proof","return-confirmation","cleared").contains(op))
      scope+="/"+body.n("requestId");
    if(op.equals("links") || op.equals("offline")) scope+="/"+body.n("confirmedMessageId");
    return scope;
  }

  Row finish(long user,String key,String op,long target,Row body,Row value,
             java.util.function.UnaryOperator<Row> complete) {
    String resource=scope(op,target,body);
    String token=prefix(key)+hash(resource);
    Row saved=db.find("select response from request_replay where actor=? and token=?",user,token);
    if(saved==null) return complete.apply(value); // V0.3 receipt
    if(saved.sub("response").is("finished","true","1")) return saved.sub("response").sub("value");
    Row result=complete.apply(value);
    return db.tx.execute(st->{
      authorize(user,resource);
      Row r=db.one("select response from request_replay where actor=? and token=? for update",user,token).sub("response");
      if(r.is("finished","true","1")) return r.sub("value");
      r.put("value",result);
      r.put("finished",true);
      db.update("update request_replay set response=? where actor=? and token=?",json(r),user,token);
      return result;
    });
  }

  Row run(long user,String key,String op,long target,Row body,Supplier<Row> work) {
    String resource=scope(op,target,body);
    // Frozen clients used actor + raw key. Re-authorize exact V0.3 requests before
    // returning their original payload. A mismatched legacy digest cannot identify its target.
    prefix(key);
    Row old=db.find("select fingerprint,response from request_replay where actor=? and token=?",user,key);
    if(old!=null) {
      authorize(user,resource);
      String original=switch(op) {
        case "new" -> "editnull";
        case "intents","conversations" -> "/api/v1/"+op;
        case "accept","reject","withdrawIntent" -> "/api/v1/intents/"+target+"/"+(op.equals("withdrawIntent")?"withdraw":op);
        case "messages","confirm" -> "/api/v1/conversations/"+target+"/"+op;
        default -> op+target;
      };
      check(hash(original+json(body)).equals(old.s("fingerprint")));
      return old.sub("response");
    }
    boolean external=java.util.Set.of("payments","links","offline","receipt").contains(op);
    return db.replay(user,key,resource,body,()->authorize(user,resource),work,external);
  }

  Row lookup(long user,String key) {
    var hits=db.list("select response from request_replay where actor=? and token like ? and response is not null",
        user,prefix(key)+"%");
    if(hits.isEmpty()) {
      if(db.find("select actor from request_replay where actor=? and token=?",user,key)!=null)
        throw new Fault(409,"历史请求请按原入口和参数核对");
      return row("committed",false);
    }
    for(Row hit:hits) authorize(user,hit.sub("response").need("scope"));
    if(hits.size()>1) throw new Fault(409,"请求键对应多个操作，请按原操作和原参数核对");
    return row("committed",true,"result",hits.get(0).sub("response").sub("value"));
  }
}
