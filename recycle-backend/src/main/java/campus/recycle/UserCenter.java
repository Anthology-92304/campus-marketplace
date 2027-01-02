package campus.recycle;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.client.*;
import static campus.recycle.Fault.check;

/** All identities, roles and point grants come from A. No local account table. */
@RestController
@RequestMapping("/api/v1/workbench")
class UserCenter {
    private final RestClient users;

    UserCenter(@Value("${campus.user-url}") String url) {
        var factory=new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(2000);
        factory.setReadTimeout(4000);
        users=RestClient.builder().baseUrl(url+"/api/v1").requestFactory(factory).build();
    }

    private JsonNode call(RestClient.RequestHeadersSpec<?> request) {
        try {
            var reply=request.retrieve().body(JsonNode.class);
            check(reply!=null && reply.path("code").asInt(-1)==0,503,"用户服务响应异常");
            return reply.path("data");
        } catch (HttpClientErrorException e) {
            var body=e.getResponseBodyAs(JsonNode.class);
            throw new Fault(e.getStatusCode().value(),body==null?"登录或权限校验失败":body.path("msg").asText("请求失败"));
        } catch (RestClientException e) {
            throw new Fault(503,"无法核验账号，请检查用户服务");
        }
    }

    record Credentials(String account,String password) {}

    @PostMapping("/login")
    Reply login(@RequestBody Credentials form) {
        check(form.account()!=null && form.password()!=null,400,"请填写账号和密码");
        var auth=call(users.post().uri("/auth/login").header("Idempotency-Key",UUID.randomUUID().toString())
            .body(Map.of("account",form.account(),"password",form.password(),"device","回收工作台")));
        return Reply.ok(Map.of("accessToken",auth.path("accessToken").asText()));
    }

    @DeleteMapping("/session")
    Reply logout(@RequestHeader("Authorization") String auth) {
        call(users.delete().uri("/auth/sessions/current").header("Authorization",auth)
            .header("Idempotency-Key",UUID.randomUUID().toString()));
        return Reply.ok(null);
    }

    record Actor(long id,String nickname,boolean student,Set<Long> points) {
        void staff(long point) { check(points.contains(point),403,"没有该服务点的办理权限"); }
    }

    Actor current(String auth) {
        // /me includes the result of Accounts.permissions along with the authenticated id.
        JsonNode me=call(users.get().uri("/me").header("Authorization",auth));
        long id=me.path("id").asLong();
        check(id>0,401,"登录已失效");
        Set<Long> points=new TreeSet<>();
        for (var role:me.path("roles")) {
            if ("RECYCLE_STAFF".equals(role.asText())) {
                for (var p:me.path("pointIds")) if (p.asLong()>0) points.add(p.asLong());
            }
        }
        boolean allowed=false;
        for (var action:me.path("permissions")) if ("RECYCLE".equals(action.asText())) allowed=true;
        return new Actor(id,me.path("nickname").asText(),"APPROVED".equals(me.path("campus").asText()) && allowed,points);
    }

    @GetMapping("/me")
    Reply me(@RequestHeader("Authorization") String auth) { return Reply.ok(current(auth)); }
}
