package campus.gift;

import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;
import org.springframework.boot.CommandLineRunner;

@Component
@Profile("local")
class LocalAccounts implements CommandLineRunner {
    final GiftDb db;
    LocalAccounts(GiftDb db) { this.db=db; }

    public void run(String... args) {
        String[] names={"林晓","陈屿","方晴","周宁","审核员"};
        for (int i=1;i<=names.length;i++) {
            db.sql.update("merge into gift_account(id,nickname,eligible,moderator) key(id) values(?,?,true,?)",i,names[i-1],i==5);
            db.sql.update("merge into gift_session(token_hash,user_id,expires_at) key(token_hash) values(?,?,?)",
                GiftDb.hash("local-"+i),i,"2099-01-01 00:00:00");
        }
    }
}
