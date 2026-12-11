package kr.ckj.epicro;

import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.SecureRandom;
import java.security.interfaces.ECPublicKey;
import java.security.spec.ECGenParameterSpec;
import java.security.spec.ECParameterSpec;
import java.security.spec.ECPoint;
import java.security.spec.ECPublicKeySpec;
import java.security.spec.PKCS8EncodedKeySpec;
import java.util.Arrays;

import javax.crypto.Cipher;
import javax.crypto.KeyAgreement;
import javax.crypto.Mac;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * 웹 푸시 암호 (RFC 8291 aes128gcm): 받는 쪽 키 만들기와 받은 알림 풀기.
 * 사이트 서버가 크롬에 보내는 것과 같은 암호문을 앱이 직접 풂
 */
final class WebPushCrypto {
    private WebPushCrypto() { }

    private static ECParameterSpec p256;

    /** P-256 곡선 정보 (한 번 만들어 둠) */
    static synchronized ECParameterSpec curve() throws Exception {
        if (p256 == null) p256 = ((ECPublicKey) newKeys().getPublic()).getParams();
        return p256;
    }

    static KeyPair newKeys() throws Exception {
        KeyPairGenerator g = KeyPairGenerator.getInstance("EC");
        g.initialize(new ECGenParameterSpec("secp256r1"));
        return g.generateKeyPair();
    }

    static byte[] newAuth() {
        byte[] a = new byte[16];
        new SecureRandom().nextBytes(a);
        return a;
    }

    /** 공개키 → 65바이트 (0x04 | X | Y) */
    static byte[] raw(PublicKey pub) {
        ECPoint w = ((ECPublicKey) pub).getW();
        byte[] out = new byte[65];
        out[0] = 4;
        put32(w.getAffineX(), out, 1);
        put32(w.getAffineY(), out, 33);
        return out;
    }

    private static void put32(BigInteger n, byte[] out, int at) {
        byte[] b = n.toByteArray();
        int len = Math.min(b.length, 32);
        System.arraycopy(b, b.length - len, out, at + 32 - len, len);
    }

    static PublicKey fromRaw(byte[] raw, ECParameterSpec params) throws Exception {
        BigInteger x = new BigInteger(1, Arrays.copyOfRange(raw, 1, 33));
        BigInteger y = new BigInteger(1, Arrays.copyOfRange(raw, 33, 65));
        return KeyFactory.getInstance("EC").generatePublic(new ECPublicKeySpec(new ECPoint(x, y), params));
    }

    static PrivateKey privateFrom(byte[] pkcs8) throws Exception {
        return KeyFactory.getInstance("EC").generatePrivate(new PKCS8EncodedKeySpec(pkcs8));
    }

    private static final int B64 = android.util.Base64.URL_SAFE | android.util.Base64.NO_PADDING | android.util.Base64.NO_WRAP;
    static String b64u(byte[] b) { return android.util.Base64.encodeToString(b, B64); }
    static byte[] unb64u(String s) { return android.util.Base64.decode(s.replace('+', '-').replace('/', '_').replace("=", ""), B64); }

    private static byte[] hmac(byte[] key, byte[]... parts) throws Exception {
        Mac m = Mac.getInstance("HmacSHA256");
        m.init(new SecretKeySpec(key, "HmacSHA256"));
        for (byte[] p : parts) m.update(p);
        return m.doFinal();
    }

    private static byte[] cat(byte[]... parts) {
        int n = 0;
        for (byte[] p : parts) n += p.length;
        byte[] out = new byte[n];
        int at = 0;
        for (byte[] p : parts) { System.arraycopy(p, 0, out, at, p.length); at += p.length; }
        return out;
    }

    /** aes128gcm 본문 풀기 (레코드 1개) */
    static byte[] decrypt(byte[] body, PrivateKey priv, PublicKey pub, byte[] auth) throws Exception {
        byte[] salt = Arrays.copyOfRange(body, 0, 16);
        int idlen = body[20] & 0xff;
        byte[] senderRaw = Arrays.copyOfRange(body, 21, 21 + idlen);
        byte[] cipherText = Arrays.copyOfRange(body, 21 + idlen, body.length);

        PublicKey sender = fromRaw(senderRaw, ((ECPublicKey) pub).getParams());
        KeyAgreement ka = KeyAgreement.getInstance("ECDH");
        ka.init(priv);
        ka.doPhase(sender, true);
        byte[] ecdh = ka.generateSecret();

        byte[] uaPub = raw(pub);
        byte[] prkKey = hmac(auth, ecdh);
        byte[] ikm = hmac(prkKey, "WebPush: info\0".getBytes(StandardCharsets.US_ASCII), uaPub, senderRaw, new byte[]{1});
        byte[] prk = hmac(salt, ikm);
        byte[] cek = Arrays.copyOf(hmac(prk, "Content-Encoding: aes128gcm\0".getBytes(StandardCharsets.US_ASCII), new byte[]{1}), 16);
        byte[] nonce = Arrays.copyOf(hmac(prk, "Content-Encoding: nonce\0".getBytes(StandardCharsets.US_ASCII), new byte[]{1}), 12);

        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.DECRYPT_MODE, new SecretKeySpec(cek, "AES"), new GCMParameterSpec(128, nonce));
        byte[] plain = c.doFinal(cipherText);
        int end = plain.length - 1;
        while (end >= 0 && plain[end] == 0) end--; // 뒤 채움 0 들
        if (end >= 0 && (plain[end] == 2 || plain[end] == 1)) return Arrays.copyOf(plain, end); // 구분 바이트
        return plain;
    }
}
