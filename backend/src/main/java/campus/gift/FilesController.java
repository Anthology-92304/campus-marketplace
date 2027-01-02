package campus.gift;

import static campus.gift.Api.*;

import java.io.*;
import java.util.*;
import javax.imageio.ImageIO;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/v1/files")
class FilesController {

  final GiftDb db;

  FilesController(GiftDb db) {
    this.db = db;
  }

  static void check(GiftDb db, long actor, String ref, String purpose) {
    require(
      db.count(
        "select count(*) from gift_file where ref=? and owner_id=? and purpose=?",
        ref,
        actor,
        purpose
      ) ==
      1,
      403,
      "图片归属或用途不符"
    );
  }

  @PostMapping
  Object upload(
    @RequestParam MultipartFile file,
    @RequestParam(defaultValue = "gift") String purpose,
    @RequestParam(required = false) Long targetId
  ) throws IOException {
    long owner = db.user();
    require(!file.isEmpty() && file.getSize() <= 2 * 1024 * 1024, 400, "图片大小须在 2 MB 以内");
    if ("evidence".equals(purpose)) {
      require(targetId != null && targetId > 0, 400, "请指定投诉对应的交接");
      HandoverController.participant(db, targetId, owner, false);
    } else {
      require(targetId == null, 400, "赠品图片不能绑定交接");
    }
    require(Set.of("gift", "evidence").contains(purpose), 400, "图片用途无效");
    byte[] raw = file.getBytes();
    var output = new ByteArrayOutputStream();
    try (var stream = ImageIO.createImageInputStream(new ByteArrayInputStream(raw))) {
      var readers = ImageIO.getImageReaders(stream);
      require(readers.hasNext(), 400, "需要 JPG 或 PNG 图片");
      var reader = readers.next();
      try {
        reader.setInput(stream);
        require(
          Set.of("JPEG", "PNG").contains(reader.getFormatName().toUpperCase(Locale.ROOT)) &&
          (long) reader.getWidth(0) * reader.getHeight(0) <= 16000000,
          400,
          "请压缩图片后再试"
        );
        ImageIO.write(reader.read(0), "png", output);
        require(output.size() < 16000000, 400, "请压缩图片后再试");
      } finally {
        reader.dispose();
      }
    } catch (IOException e) {
      throw new Failure(400, "图片无法解码");
    }
    String operation = targetId == null ? "file/gift" : "file/evidence/" + targetId;
    return db.write(operation, GiftDb.hash(Base64.getEncoder().encodeToString(raw)), actor -> {
      String ref = UUID.randomUUID().toString();
      db.sql.update("insert into gift_file values(?,?,?,?)", ref, actor, purpose, output.toByteArray());
      if (targetId != null) {
        db.sql.update("insert into gift_evidence(ref,handover_id) values(?,?)", ref, targetId);
      }
      return Map.of("ref", ref, "type", "image/png", "size", output.size(), "previewUrl", "/api/v1/files/" + ref);
    });
  }

  @GetMapping(value = "/{ref}", produces = "image/png")
  ResponseEntity<byte[]> view(@PathVariable String ref) {
    var info = db.one("select owner_id,purpose from gift_file where ref=?", ref);
    if ("evidence".equals(info.get("purpose"))) {
      // A private upload is not shared with the other party or with general gift moderators.
      require(info.get("ownerId").equals(db.user()), 403, "无权查看此凭证");
    } else if (db.count(
      "select count(*)" + GiftController.JOIN + "where " + GiftController.PUBLIC +
      " and locate(concat(',',?,','),concat(',',i.images,','))>0", ref
    ) == 0) {
      long user = db.user();
      require(info.get("ownerId").equals(user) ||
        db.count("select count(*) from gift_account where id=? and moderator=true", user) == 1,
        403, "尚未公开");
    }
    byte[] content = db.sql.queryForObject("select payload from gift_file where ref=?", byte[].class, ref);
    return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(content);
  }
}
