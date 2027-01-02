package campus.gift;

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
    if (header==null || !header.matches("Bearer [a-f0-9]{64}")) throw new Api.Failure(401,"请先在用户中心登录");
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
      if (code==401 || code==403) throw new Api.Failure(code,code==401?"登录已失效":"账号已冻结或服务未获授权");
    } catch (RestClientException offline) {
      // Refuse business operations when the identity provider is unavailable.
    }
    throw new Api.Failure(503,"用户服务暂时不可用");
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
        SELECT count(*) FROM gift_listing g JOIN item i ON i.item_id=g.item_id
        WHERE i.seller_id=? AND i.deleted_at IS NULL AND (g.gift_status IN ('开放申请','待交接')
          OR i.visibility_status='待审核')
        """,Integer.class,uid)>0) blockers.add("请先结束赠送或完成交接");
    if (db.queryForObject("""
        SELECT count(*) FROM claim_application a LEFT JOIN gift_handover h ON h.application_id=a.application_id
        WHERE a.applicant_id=? AND (a.status='待处理' OR h.status='待交接')
        """,Integer.class,uid)>0) blockers.add("请先处理赠品申请或交接");
    return blockers;
  }
}
