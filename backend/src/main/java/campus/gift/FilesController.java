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
  Object upload(@RequestParam MultipartFile file, @RequestParam(defaultValue = "gift") String purpose)
    throws IOException {
    db.user();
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
    return db.write("file/" + purpose, GiftDb.hash(Base64.getEncoder().encodeToString(raw)), actor -> {
      String ref = UUID.randomUUID().toString();
      db.sql.update("insert into gift_file values(?,?,?,?)", ref, actor, purpose, output.toByteArray());
      return Map.of("ref", ref);
    });
  }

  @GetMapping(value = "/{ref}", produces = "image/png")
  ResponseEntity<byte[]> view(@PathVariable String ref) {
    var files = db.sql.query(
      "select payload from gift_file where ref=? and purpose='gift'",
      (rs, n) -> rs.getBytes(1),
      ref
    );
    require(!files.isEmpty(), 404, "无此图片");
    if (
      db.count(
        "select count(*)" +
        GiftController.JOIN +
        "where " +
        GiftController.PUBLIC +
        " and locate(concat(',',?,','),concat(',',i.images,','))>0",
        ref
      ) ==
      0
    ) {
      long user = db.user();
      require(
        db.count(
          "select count(*) from gift_file f join gift_account a on a.id=? where ref=? and (owner_id=a.id or a.moderator=true)",
          user,
          ref
        ) ==
        1,
        403,
        "尚未公开"
      );
    }
    return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(files.get(0));
  }
}
