package campus.user;

import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

/** Opt in only in deployments that run the recycle service. */
@Component
@ConditionalOnProperty(name="campus.recycle-key")
class RecycleClosureCheck implements ClosureCheck {
    private final RestClient client;

    RecycleClosureCheck(@Value("${campus.recycle-key}") String key,
                        @Value("${campus.recycle-url:http://127.0.0.1:8083}") String url) {
        if (key.isBlank() || key.length()<24) throw new IllegalArgumentException("回收服务密钥过短");
        var factory=new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(1500);
        factory.setReadTimeout(3000);
        client=RestClient.builder().baseUrl(url).requestFactory(factory)
            .defaultHeader("X-Campus-Key",key).build();
    }

    @Override
    public List<String> blockers(long userId) {
        try {
            String[] result=client.get().uri("/internal/closure/{id}",userId).retrieve().body(String[].class);
            if (result!=null) return List.of(result);
        } catch (org.springframework.web.client.RestClientException unavailable) {
            // An unavailable service cannot establish eligibility.
        }
        return List.of("无法核实回收业务，请稍后重试");
    }
}
