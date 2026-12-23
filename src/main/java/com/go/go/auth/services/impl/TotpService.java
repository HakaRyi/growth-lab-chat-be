package com.go.go.auth.services.impl;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.stereotype.Service;

@Service
public class TotpService {
  private static final String BASE32 = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567";
  private static final int SECRET_BYTES = 20;
  private static final int WINDOW = 1;
  private static final int IV_BYTES = 12;
  private final SecureRandom random = new SecureRandom();
  private final byte[] encryptionKey;

  public TotpService(
      @org.springframework.beans.factory.annotation.Value("${security.jwt.secret}")
          String jwtSecret) {
    this.encryptionKey = sha256(jwtSecret);
  }

  public String generateSecret() {
    byte[] bytes = new byte[SECRET_BYTES];
    random.nextBytes(bytes);
    return base32Encode(bytes);
  }

  public String encrypt(String secret) {
    try {
      byte[] iv = new byte[IV_BYTES];
      random.nextBytes(iv);
      Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
      cipher.init(
          Cipher.ENCRYPT_MODE,
          new SecretKeySpec(encryptionKey, "AES"),
          new GCMParameterSpec(128, iv));
      byte[] ciphertext = cipher.doFinal(secret.getBytes(StandardCharsets.UTF_8));
      return Base64.getUrlEncoder()
          .withoutPadding()
          .encodeToString(
              ByteBuffer.allocate(iv.length + ciphertext.length).put(iv).put(ciphertext).array());
    } catch (Exception exception) {
      throw new IllegalStateException("Could not encrypt MFA secret", exception);
    }
  }

  public String decrypt(String encrypted) {
    try {
      byte[] packed = Base64.getUrlDecoder().decode(encrypted);
      byte[] iv = java.util.Arrays.copyOfRange(packed, 0, IV_BYTES);
      byte[] ciphertext = java.util.Arrays.copyOfRange(packed, IV_BYTES, packed.length);
      Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
      cipher.init(
          Cipher.DECRYPT_MODE,
          new SecretKeySpec(encryptionKey, "AES"),
          new GCMParameterSpec(128, iv));
      return new String(cipher.doFinal(ciphertext), StandardCharsets.UTF_8);
    } catch (Exception exception) {
      throw new IllegalStateException("Could not decrypt MFA secret", exception);
    }
  }

  public boolean matches(String secret, String code, Instant now) {
    long counter = now.getEpochSecond() / 30;
    for (long offset = -WINDOW; offset <= WINDOW; offset++) {
      if (java.security.MessageDigest.isEqual(
          generateCode(secret, counter + offset).getBytes(StandardCharsets.US_ASCII),
          code.getBytes(StandardCharsets.US_ASCII))) return true;
    }
    return false;
  }

  public java.util.List<String> generateRecoveryCodes(int count) {
    java.util.List<String> codes = new java.util.ArrayList<>(count);
    for (int index = 0; index < count; index++) {
      String alphabet = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
      StringBuilder raw = new StringBuilder(10);
      for (int character = 0; character < 10; character++)
        raw.append(alphabet.charAt(random.nextInt(alphabet.length())));
      codes.add(raw.substring(0, 5) + "-" + raw.substring(5));
    }
    return codes;
  }

  public String hashRecoveryCode(String code) {
    return HexFormat.of().formatHex(sha256(normalizeRecoveryCode(code)));
  }

  public String normalizeRecoveryCode(String code) {
    return code == null ? "" : code.replace("-", "").trim().toUpperCase(java.util.Locale.ROOT);
  }

  public String otpauthUri(String email, String secret) {
    return "otpauth://totp/Project%20Go:"
        + urlEncode(email)
        + "?secret="
        + secret
        + "&issuer=Project%20Go&algorithm=SHA1&digits=6&period=30";
  }

  private String generateCode(String secret, long counter) {
    try {
      Mac mac = Mac.getInstance("HmacSHA1");
      mac.init(new SecretKeySpec(base32Decode(secret), "HmacSHA1"));
      byte[] hash = mac.doFinal(ByteBuffer.allocate(8).putLong(counter).array());
      int offset = hash[hash.length - 1] & 0xf;
      int binary =
          ((hash[offset] & 0x7f) << 24)
              | ((hash[offset + 1] & 0xff) << 16)
              | ((hash[offset + 2] & 0xff) << 8)
              | (hash[offset + 3] & 0xff);
      return String.format("%06d", binary % 1_000_000);
    } catch (Exception exception) {
      throw new IllegalStateException("Could not calculate MFA code", exception);
    }
  }

  private static byte[] sha256(String value) {
    try {
      return MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
    } catch (Exception exception) {
      throw new IllegalStateException(exception);
    }
  }

  private static String base32Encode(byte[] input) {
    StringBuilder output = new StringBuilder();
    int buffer = 0;
    int bits = 0;
    for (byte value : input) {
      buffer = (buffer << 8) | (value & 0xff);
      bits += 8;
      while (bits >= 5) {
        output.append(BASE32.charAt((buffer >> (bits - 5)) & 31));
        bits -= 5;
      }
    }
    if (bits > 0) output.append(BASE32.charAt((buffer << (5 - bits)) & 31));
    return output.toString();
  }

  private static byte[] base32Decode(String input) {
    ByteBuffer output = ByteBuffer.allocate(input.length() * 5 / 8);
    int buffer = 0;
    int bits = 0;
    for (char value : input.toUpperCase().toCharArray()) {
      int index = BASE32.indexOf(value);
      if (index < 0) throw new IllegalArgumentException("Invalid base32 secret");
      buffer = (buffer << 5) | index;
      bits += 5;
      if (bits >= 8) {
        output.put((byte) ((buffer >> (bits - 8)) & 0xff));
        bits -= 8;
      }
    }
    byte[] bytes = new byte[output.position()];
    output.flip();
    output.get(bytes);
    return bytes;
  }

  private static String urlEncode(String value) {
    return java.net.URLEncoder.encode(value, StandardCharsets.UTF_8).replace("+", "%20");
  }
}
