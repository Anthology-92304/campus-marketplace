package campus.user;

import com.fasterxml.jackson.databind.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.*;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(properties={"spring.datasource.url=jdbc:h2:mem:users;MODE=MySQL;DATABASE_TO_LOWER=TRUE",
        "UM_ADMIN=root@test.edu","UM_ADMIN_PASSWORD=password123"})
@ActiveProfiles("local")
@AutoConfigureMockMvc
class UserFlowTest {
    @Autowired Support support;
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    final String api="/api/v1";
    final String pw="password123";

    JsonNode call(MockHttpServletRequestBuilder req,String token,Object body,int status) throws Exception {
        if (body!=null) req.contentType("application/json").content(json.writeValueAsBytes(body));
        if (token!=null) req.header("Authorization","Bearer "+token);
        req.header("Idempotency-Key",UUID.randomUUID().toString());
        byte[] response=mvc.perform(req).andExpect(status().is(status)).andReturn().getResponse().getContentAsByteArray();
        var result=json.readTree(response);
        assertTrue(result.has("code") && result.has("msg") && result.has("data"));
        return result.get("data");
    }

    Map<String,String> code(String account,String purpose) throws Exception {
        var reply=call(post(api+"/auth/codes"),null,Map.of("account",account,"purpose",purpose),200);
        var body=new HashMap<String,String>();
        body.put("account",account);
        body.put("code",reply.get("localCode").asText());
        body.put("challengeId",reply.get("challengeId").asText());
        return body;
    }

    String login(String name) throws Exception {
        return call(post(api+"/auth/login"),null,Map.of("account",name,"password",pw),200).get("accessToken").asText();
    }

    String create(String account) throws Exception {
        var body=code(account,"REGISTER");
        body.putAll(Map.of("nickname","同学","password",pw,"acceptedTerms","true"));
        call(post(api+"/auth/register"),null,body,200);
        call(post(api+"/auth/register"),null,body,400);
        return login(account);
    }

    long apply(String user, String studentId) throws Exception {
        var request=multipart(api+"/me/campus-verifications")
                .file("material",Base64.getDecoder().decode("iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mP8z8DwHwAFgAI/ScL1WQAAAABJRU5ErkJggg=="))
                .param("realName","李同学").param("studentId",studentId);
        return call(request,user,null,200).get("applicationId").asLong();
    }

    @Test void reviewAndLimit() throws Exception {
        String admin=login("root@test.edu");
        String student=create("student@test.edu");
        long uid=call(get(api+"/me"),student,null,200).get("id").asLong();
        assertFalse(call(get(api+"/me"),student,null,200).get("eligible").asBoolean());
        String path=api+"/admin/campus-verifications/"+apply(student,"20261123")+"/decision";
        var ok=Map.of("decision","APPROVED");
        call(post(path),student,ok,403);
        call(post(path),admin,ok,200);
        call(post(path),admin,ok,400);
        assertTrue(call(get(api+"/me"),student,null,200).get("eligible").asBoolean());
        String other=create("other@test.edu");
        call(post(api+"/admin/campus-verifications/"+apply(other,"20261123")+"/decision"),admin,ok,409);
        var profile=call(get(api+"/users/"+uid+"/public-profile"),other,null,200);
        assertTrue(profile.path("contact").isNull());
        assertFalse(profile.has("student_id"));
        String url=api+"/admin/users/"+uid+"/restrictions";
        long rid=call(post(url),admin,Map.of("kind","LIMIT","scope","GIFT","reason","测试限制"),200).get("restrictionId").asLong();
        assertFalse(call(get(api+"/me"),student,null,200).get("eligible").asBoolean());
        call(post(api+"/admin/restrictions/"+rid+"/release"),admin,Map.of("reason","核查完成"),200);
        assertTrue(call(get(api+"/me"),student,null,200).get("eligible").asBoolean());
        call(post(url),admin,Map.of("kind","FREEZE","reason","测试冻结"),200);
        call(get(api+"/me"),student,null,401);
        call(post(api+"/auth/login"),null,Map.of("account","student@test.edu","password",pw),403);
    }

    @Test void sessions() throws Exception {
        String user=create("device@test.edu");
        String second=login("device@test.edu");
        assertEquals(2,call(get(api+"/auth/sessions"),user,null,200).size());
        call(delete(api+"/auth/sessions/current"),second,null,200);
        call(get(api+"/me"),second,null,401);
        call(put(api+"/me/password"),user,Map.of("oldPassword","wrong","newPassword","newpass123"),400);
        call(put(api+"/me/password"),user,Map.of("oldPassword",pw,"newPassword","newpass123"),200);
        call(get(api+"/me"),user,null,401);
    }

    @Test void recoveryRequiresTicketAndFreshCode() throws Exception {
        String admin=login("root@test.edu");
        String user=create("lost@test.edu");
        var approve=Map.of("decision","APPROVED");
        String campus=api+"/admin/campus-verifications/"+apply(user,"20265555")+"/decision";
        call(post(campus),admin,approve,200);
        String next="new@test.edu";
        var proof=code(next,"RECOVER");
        var request=multipart(api+"/auth/recoveries")
                .file("material",Base64.getDecoder().decode("iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mP8z8DwHwAFgAI/ScL1WQAAAABJRU5ErkJggg=="))
                .param("account","lost@test.edu").param("newContact",next)
                .param("challengeId",proof.get("challengeId")).param("code",proof.get("code"))
                .param("realName","李同学").param("studentId","20265555");
        var result=call(request,null,null,200);
        String ticket=result.get("ticket").asText();
        String id=result.get("applicationId").asText();
        String path=api+"/auth/recoveries/"+id;
        String header="X-Recovery-Ticket";
        call(get(path).header(header,"bad"),null,null,404);
        call(post(path+"/complete").header(header,ticket),null,proof,404);
        call(post(api+"/admin/recoveries/"+id+"/decision"),admin,approve,200);
        call(get(api+"/me"),user,null,401);
        call(post(path+"/complete").header(header,ticket),null,proof,400);
        support.db.update("DELETE FROM um_challenge WHERE account=?",next);
        var fresh=code(next,"RECOVER");
        fresh.put("newPassword",pw);
        call(post(path+"/complete").header(header,ticket),null,fresh,200);
        call(get(path).header(header,ticket),null,null,404);
        assertEquals("APPROVED",call(get(api+"/me"),login(next),null,200).get("campus").asText());
    }

    @Test void privateMaterialAndProfile() throws Exception {
        String owner=create("file@test.edu");
        String other=create("reader@test.edu");
        var reply=call(multipart(api+"/me/verification-materials")
                .file("material",Base64.getDecoder().decode("iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mP8z8DwHwAFgAI/ScL1WQAAAABJRU5ErkJggg==")),
                owner,null,200);
        var data=Map.of("realName","林同学","studentId","20264444","materialIds",List.of(reply.get("materialId").asText()));
        String path=api+"/me/campus-verifications";
        call(post(path),other,data,400);
        long id=call(post(path),owner,data,200).get("applicationId").asLong();
        call(post(path),owner,data,400);
        String detail=api+"/admin/campus-verifications/"+id;
        call(get(detail),other,null,403);
        String admin=login("root@test.edu");
        assertTrue(call(get(detail),admin,null,200).get("evidence").asText().startsWith("iVBOR"));
        call(post(detail+"/decision"),admin,Map.of("decision","REJECTED","reason","请补充有效期"),200);
        assertEquals("请补充有效期",call(get(path+"/latest"),owner,null,200).get("reason").asText());
        var profile=call(put(api+"/me/profile"),owner,Map.of("nickname","修改后","shareContact","true"),200);
        var pub=call(get(api+"/users/"+profile.get("id")+"/public-profile"),other,null,200);
        assertEquals("file@test.edu",pub.get("contact").asText());
        assertEquals("修改后",pub.get("nickname").asText());
    }

    @Test void retries() throws Exception {
        var req=post(api+"/auth/login").contentType("application/json");
        var login=Map.of("account","root@test.edu","password",pw);
        req.content(json.writeValueAsString(login));
        mvc.perform(req).andExpect(status().isBadRequest());
        req.header("Idempotency-Key",UUID.randomUUID().toString());
        var first=mvc.perform(req).andExpect(status().isOk()).andReturn().getResponse();
        var second=mvc.perform(req).andExpect(status().isOk()).andReturn().getResponse();
        assertEquals(first.getContentAsString(),second.getContentAsString());
        assertNotNull(first.getHeader("X-Request-Id"));
        assertNotEquals(first.getHeader("X-Request-Id"),second.getHeader("X-Request-Id"));
        req.content("{}");
        mvc.perform(req).andExpect(status().isConflict());
    }

    @Test void staffAndClosure() throws Exception {
        String user=create("staff@test.edu");
        String admin=login("root@test.edu");
        String uid=call(get(api+"/me"),user,null,200).get("id").asText();
        String path=api+"/admin/recycle-service-points/42/staff-grants";
        var data=Map.of("staffUserId",uid);
        call(post(path),user,data,403);
        call(post(path),admin,data,400);
        call(put(api+"/admin/users/"+uid+"/roles"),admin,Map.of("role","RECYCLE_STAFF"),200);
        user=login("staff@test.edu");
        call(post(path.replace("/42/","/43/")),admin,data,404);
        long id=call(post(path),admin,data,200).get("grantId").asLong();
        assertEquals(id,call(post(path),admin,data,200).get("grantId").asLong());
        assertEquals(42,call(get(api+"/me/permissions"),user,null,200).get("pointIds").get(0).asInt());
        assertFalse(call(get(api+"/me/closure-eligibility"),user,null,200).get("eligible").asBoolean());
        call(post(path+"/"+id+"/revoke"),admin,Map.of("reason","交接"),200);
        support.db.update("DELETE FROM um_challenge WHERE account='staff@test.edu'");
        var body=code("staff@test.edu","CLOSE");
        body.putAll(Map.of("password",pw,"confirmed","true"));
        call(post(api+"/me/closure"),user,body,200);
        call(get(api+"/me"),user,null,401);
    }
}
