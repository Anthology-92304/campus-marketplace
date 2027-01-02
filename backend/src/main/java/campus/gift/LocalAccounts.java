package campus.gift;

import org.springframework.boot.CommandLineRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

@Component
@Profile("local & !campus")
class LocalAccounts implements CommandLineRunner {

  final GiftDb db;

  LocalAccounts(GiftDb db) {
    this.db = db;
  }

  public void run(String... args) throws Exception {
    String[] names = { "林晓", "陈屿", "方晴", "周宁", "审核员" };
    for (int i = 1; i <= names.length; i++) {
      db.sql.update(
        "merge into gift_account(id,nickname,eligible,moderator) key(id) values(?,?,?,?)",
        i,
        names[i - 1],
        i != 5,
        i == 5
      );
      db.sql.update(
        "merge into gift_session(token_hash,user_id,expires_at) key(token_hash) values(?,?,?)",
        GiftDb.hash("local-" + i),
        i,
        "2099-01-01 00:00:00"
      );
    }
    if (db.count("select count(*) from gift_listing") > 0) return;
    String[][] samples = {
      { "books", "英文原版书一套", "学习资料", "八成新", "英文阅读练习用书，部分页面有铅笔批注。" },
      { "lamp", "深灰色阅读台灯", "生活用品", "九成新", "灯臂角度可调，带电源线，适合宿舍书桌。" },
      { "plant", "桌面多肉盆栽", "生活用品", "九成新", "连盆赠送，适合有散射光的窗台。" },
      { "camera", "入门款数码相机", "数码电器", "有使用痕迹", "机身有划痕，可以正常拍摄，需自备存储卡。" },
      { "bag", "藏青色双肩背包", "生活用品", "八成新", "可装笔记本和课本，肩带有磨损。" },
      { "cup", "白色陶瓷杯", "生活用品", "全新", "活动赠品，未使用。" },
    };
    db.tx.executeWithoutResult(status -> {
      for (int n = samples.length - 1; n >= 0; n--) {
        var sample = samples[n];
        int seller = (n % 4) + 1;
        String ref = "demo-" + sample[0];
        try (var file = getClass().getResourceAsStream("/demo/" + sample[0] + ".jpg")) {
          var img = javax.imageio.ImageIO.read(file);
          var png = new java.io.ByteArrayOutputStream();
          javax.imageio.ImageIO.write(img, "png", png);
          db.sql.update("insert into gift_file values(?,?,?,?)", ref, seller, "gift", png.toByteArray());
        } catch (java.io.IOException e) {
          throw new IllegalStateException(e);
        }
        long item = db.insert(
          "insert into item(seller_id,name,category,description,images,visibility_status,publish_time) " +
          "values(?,?,?,?,?,'已公开',current_timestamp(3))",
          seller,
          sample[1],
          sample[2],
          sample[4],
          ref
        );
        db.sql.update(
          "insert into gift_listing(item_id,condition_level,gift_status) values(?,?,'开放申请')",
          item,
          sample[3]
        );
        db.sql.update("insert into gift_audit values(?,1,5,'通过',null)", item);
      }
    });
  }
}
