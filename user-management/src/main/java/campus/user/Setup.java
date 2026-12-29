package campus.user;

import java.util.*;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
class Setup implements ApplicationRunner {
    static final Set<String> ACTIONS = Set.of("BUY","SELL","GIFT","RECYCLE","MESSAGE","REVIEW");
    private final Support s;
    private final Accounts accounts;
    private final Environment env;

    Setup(Support s, Accounts accounts, Environment env) {
        this.s=s;
        this.accounts=accounts;
        this.env=env;
    }

    @Transactional
    public void run(ApplicationArguments args) {
        if (!s.exists("SELECT id FROM um_permission_seed")) {
            s.db.update("INSERT INTO um_permission_seed VALUES(1)");
            for (String action : ACTIONS)
                s.db.update("INSERT INTO um_permission VALUES('USER',?)",action);
        }
        if (s.exists("SELECT user_id FROM um_role WHERE role_name='ADMIN'")) return;
        String admin = env.getProperty("UM_ADMIN");
        if (admin != null) {
            long uid=accounts.create(admin,env.getProperty("UM_ADMIN_PASSWORD"),"平台管理员","ADMIN");
            if (env.matchesProfiles("local"))
                s.db.update("INSERT INTO um_point_admin(point_id,manager_id) VALUES(42,?)",uid);
        }
    }
}
