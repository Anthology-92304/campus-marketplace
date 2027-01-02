package campus.trade;

import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.jdbc.core.JdbcTemplate;

@Component
@Profile("campus")
class CampusIdentity {
  record Member(long id,String nickname,boolean verified,boolean moderator,boolean eligible,List<String> permissions) {}
  record Reply(Member data) {}
  final RestClient users;

  CampusIdentity(@Value("${campus.key}") String key,
                 @Value("${campus.user-url:http://127.0.0.1:8081}") String url) {
    if (key.isBlank() || key.length()<24) throw new IllegalArgumentException("联调服务密钥过短");
    var factory=new SimpleClientHttpRequestFactory();
    factory.setConnectTimeout(1500);
    factory.setReadTimeout(3000);
    users=RestClient.builder().baseUrl(url+"/api/v1/internal/identity")
        .defaultHeader("X-Campus-Key",key).requestFactory(factory).build();
  }

  Member current(String header) {
    if (header==null || !header.matches("Bearer [a-f0-9]{64}")) throw new Fault(401,"请先在用户中心登录");
    return lookup(users.get().header("Authorization",header));
  }

  Member member(long id) {
    return lookup(users.get().uri("?userId={id}",id));
  }

  private Member lookup(RestClient.RequestHeadersSpec<?> call) {
    try {
      Reply reply=call.retrieve().body(Reply.class);
      if (reply!=null && reply.data()!=null) return reply.data();
    } catch (RestClientResponseException e) {
      int code=e.getStatusCode().value();
      if (code==401 || code==403) throw new Fault(code,code==401?"登录已失效":"账号已冻结或服务未获授权");
    } catch (RestClientException offline) {
      // Refuse business operations when the identity provider is unavailable.
    }
    throw new Fault(503,"用户服务暂时不可用");
  }
}

@RestController
@Profile("campus")
class ClosureEndpoint {
  private final JdbcTemplate db;
  private final String key;

  ClosureEndpoint(JdbcTemplate db,@Value("${campus.key}") String key) {
    this.db=db;
    this.key=key;
  }

  @GetMapping("/internal/closure/{uid}")
  List<String> check(@PathVariable long uid,@RequestHeader("X-Campus-Key") String secret) {
    if (!key.equals(secret)) throw new ResponseStatusException(HttpStatus.FORBIDDEN);
    List<String> blockers=new ArrayList<>();
    if (db.queryForObject("""
        SELECT count(*) FROM trade WHERE (buyerId=? OR sellerId=?) AND status NOT IN ('已完成','已取消','已关闭')
        """,Integer.class,uid,uid)>0) blockers.add("存在未结清的二手订单");
    if (db.queryForObject("SELECT count(*) FROM purchase_intent WHERE buyerId=? AND status IN ('待处理','协商中')",
          Integer.class,uid)>0) blockers.add("存在未结束的购买意向");
    if (db.queryForObject("""
        SELECT count(*) FROM item JOIN sale_listing USING(itemId)
        WHERE sellerId=? AND deletedAt IS NULL AND saleStatus='在售'
        AND visibilityStatus IN ('公开','待审核')
        """,
          Integer.class,uid)>0) blockers.add("请先下架在售或待审核的商品");
    return blockers;
  }
}
