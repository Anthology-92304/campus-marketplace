package campus.user;

import java.util.*;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.*;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.client.RestClient;
import org.springframework.http.client.SimpleClientHttpRequestFactory;

/** Only the business services may inspect eligibility. Never return credentials or contact details. */
@RestController
@ConditionalOnProperty(name="campus.key")
@RequestMapping("/api/v1/internal")
class BusinessIdentity {
    private final Support s;
    private final Accounts accounts;
    private final String key;

    BusinessIdentity(Support s, Accounts accounts, @Value("${campus.key}") String key) {
        if (key.isBlank() || key.length()<24) throw new IllegalArgumentException("联调服务密钥过短");
        this.s=s;
        this.accounts=accounts;
        this.key=key;
    }

    @GetMapping("/identity")
    @Transactional
    Object identity(@RequestHeader("X-Campus-Key") String serviceKey,
                    @RequestHeader(value="Authorization",required=false) String bearer,
                    @RequestParam(required=false) Long userId) {
        if (!key.equals(serviceKey)) throw new Fault(403,"服务凭证无效");
        long uid=userId==null?accounts.current(bearer):userId;
        var row=s.one("SELECT id,nickname,campus,closed FROM um_user WHERE id=?",uid);
        boolean enabled=!Boolean.TRUE.equals(row.get("closed")) && !accounts.restricted(uid,"LOGIN");
        boolean admin=enabled && accounts.admin(uid);
        var permissions=accounts.permissions(uid);
        return Map.of("id",uid,"nickname",row.get("nickname"),"verified",enabled && "APPROVED".equals(row.get("campus")),
                "moderator",admin,"permissions",enabled?permissions.get("permissions"):List.of(),
                "eligible",enabled && Boolean.TRUE.equals(permissions.get("eligible")));
    }
}

@org.springframework.stereotype.Component
@ConditionalOnProperty(name="campus.key")
class LinkedActivities implements ClosureCheck {
    private final RestClient client;
    private final List<String> roots;

    LinkedActivities(@Value("${campus.key}") String key,
                     @Value("${campus.gift-url:http://127.0.0.1:8082}") String gift,
                     @Value("${campus.trade-url:http://127.0.0.1:8080}") String trade) {
        var factory=new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(1500);
        factory.setReadTimeout(3000);
        client=RestClient.builder().requestFactory(factory).defaultHeader("X-Campus-Key",key).build();
        roots=List.of(gift,trade);
    }

    public List<String> blockers(long uid) {
        List<String> reasons=new ArrayList<>();
        for (String root:roots) {
            try {
                String[] result=client.get().uri(root+"/internal/closure/{id}",uid).retrieve().body(String[].class);
                if (result==null) throw new IllegalStateException();
                reasons.addAll(Arrays.asList(result));
            } catch (RuntimeException unavailable) {
                reasons.add("无法核实"+(root.equals(roots.get(0))?"赠送":"交易")+"业务，请稍后重试");
            }
        }
        return reasons;
    }
}
