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

    Map<String,Object> form(int actor) {
        var ref=UUID.randomUUID().toString();
        db.sql.update("insert into gift_file values(?,?,?,?)",ref,actor,"gift",new byte[]{1});
        return new HashMap<>(Map.of("name","英文书","description","少量批注","category","学习资料",
            "conditionLevel","八成新","images",List.of(ref)));
    }

    long publish() throws Exception {
        long id=send(1,"/gifts",form(1),200).get("listingId").asLong();
        send(5,"/gift-reviews/"+id,Map.of("contentVersion",1,"decision","通过"),200);
        return id;
    }

    @Test void versionedReview() throws Exception {
        var form=form(1);
        send(0,"/gifts",form,401);
        send(2,"/gifts",form,403);
        long id=send(1,"/gifts",form,200).get("listingId").asLong();
        var review="/gift-reviews/"+id;
        call(0,get("/api/v1/gifts/"+id),null,404,null);
        send(5,review,Map.of("contentVersion",1,"decision","驳回","reason","图片不清"),200);
        form.put("contentVersion",1);
        call(1,put("/api/v1/gifts/"+id),form,200,"edit");
        send(5,review,Map.of("contentVersion",1,"decision","通过"),409);
        send(5,review,Map.of("contentVersion",2,"decision","通过"),200);
        assertTrue(call(0,get("/api/v1/gifts?keyword=英文书"),null,200,null).get("total").asInt()>0);
    }

}
