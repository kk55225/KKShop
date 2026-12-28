package shop;

import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.*;

class Problem extends RuntimeException {
  final int code;

  Problem(int code, String msg) {
    super(msg);
    this.code = code;
  }

  static void check(boolean ok, String msg) {
    if (!ok) throw new Problem(409, msg);
  }

  static String field(String s, int max) {
    if (s == null || s.isBlank() || s.length() > max) throw new Problem(400, "请检查必填项和长度");
    return s.strip();
  }

  static String hash(String text) {
    try {
      return HexFormat.of()
          .formatHex(
              MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8)));
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException(e);
    }
  }
}
