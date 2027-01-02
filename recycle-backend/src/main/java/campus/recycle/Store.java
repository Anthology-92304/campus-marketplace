package campus.recycle;

import java.util.*;
import java.util.function.Supplier;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;
import static campus.recycle.Fault.check;

@Component
class Store {
    final JdbcTemplate db;
    private final TransactionTemplate tx;
    private final ObjectMapper json;

    Store(JdbcTemplate db,TransactionTemplate tx,ObjectMapper json) {
        this.db=db; this.tx=tx; this.json=json;
    }

    long insert(String column,String sql,Object... args) {
        var key=new GeneratedKeyHolder();
        db.update(c -> {
            var ps=c.prepareStatement(sql,new String[]{column});
            for (int i=0;i<args.length;i++) ps.setObject(i+1,args[i]);
            return ps;
        },key);
        return Objects.requireNonNull(key.getKey()).longValue();
    }

    private String encode(Object value) {
        try { return json.writeValueAsString(value); }
        catch (JsonProcessingException e) { throw new IllegalStateException(e); }
    }

    // Callers check the actor's current access to the target before looking up a replay.
    Reply write(long uid,String op,String key,Object body,Supplier<Object> work) {
        check(key.matches("[a-zA-Z0-9._:-]{8,128}"),400,"请求标识无效");
        String payload=encode(body);
        check(payload.length()<=4000,400,"请求过长");
        return tx.execute(status -> {
            try {
                db.update("INSERT INTO recycle_request(user_id,operation,request_key,payload) VALUES(?,?,?,?)",
                    uid,op,key,payload);
            } catch (DuplicateKeyException duplicate) {
                var old=db.queryForMap("SELECT payload,result FROM recycle_request WHERE user_id=? AND operation=? AND request_key=?",uid,op,key);
                check(payload.equals(old.get("payload")),409,"同一请求标识不能更改内容");
                try { return Reply.ok(json.readTree(old.get("result").toString())); }
                catch (JsonProcessingException e) { throw new IllegalStateException(e); }
            }
            var result=work.get();
            db.update("UPDATE recycle_request SET result=? WHERE user_id=? AND operation=? AND request_key=?",encode(result),uid,op,key);
            return Reply.ok(result);
        });
    }
}
