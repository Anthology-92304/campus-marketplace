package campus.gift;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import com.fasterxml.jackson.databind.*;
import java.util.*;

@SpringBootTest(properties="spring.datasource.url=jdbc:h2:mem:gift;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1")
@AutoConfigureMockMvc
@ActiveProfiles("local")
class GiftTest {
    @Autowired GiftDb db;
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;

    @Test void sessionFixtures() {
        assertEquals(5,db.count("select count(*) from gift_session"));
    }

    JsonNode call(int actor,MockHttpServletRequestBuilder req,Object body,int expected,String key) throws Exception {
        if (actor!=0) req.header("Authorization","Bearer local-"+actor);
        if (key!=null) req.header("Idempotency-Key",key);
        if (body!=null) req.contentType("application/json").content(json.writeValueAsBytes(body));
        var res=mvc.perform(req).andReturn().getResponse();
        assertEquals(expected,res.getStatus(),new String(res.getContentAsByteArray(),java.nio.charset.StandardCharsets.UTF_8));
        return json.readTree(res.getContentAsByteArray()).path("data");
    }

    JsonNode send(int actor,String url,Object body,int expected) throws Exception {
        return call(actor,post("/api/v1"+url),body,expected,UUID.randomUUID().toString());
    }
}
