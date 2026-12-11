package kr.ckj.epicro;

import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;

import java.nio.charset.StandardCharsets;
import java.security.KeyStore;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/**
 * 민감한 값(키 링크·알림 받는 키)을 폰 보안 저장소(Android Keystore)의 키로 암호화해 저장.
 * 키는 폰 밖으로 꺼낼 수 없어서 앱 저장 파일이 복사돼도 풀 수 없음.
 * 예전에 평문으로 저장된 값은 처음 읽을 때 암호화해 다시 저장 (옮기기)
 */
final class SecureStore {
    private static final String ALIAS = "epicro_store";
    private static final String PREFIX = "enc1:";
    private SecureStore() { }

    private static SecretKey cached;           // 한 번 꺼낸 키는 기억 (보안 저장소 호출이 느림)
    private static volatile boolean broken;    // 이 폰에서 암호화가 안 되면 이번 실행 동안 다시 시도하지 않음

    /** 저장된 값을 풀 수 없음이 확실할 때 (보안 저장소 키가 지워짐·값이 깨짐). 일시 오류와 구분 */
    static final class Lost extends Exception { Lost(Throwable c) { super(c); } }

    private static synchronized SecretKey key() throws Exception {
        if (cached != null) return cached;
        KeyStore ks = KeyStore.getInstance("AndroidKeyStore");
        ks.load(null);
        if (ks.containsAlias(ALIAS)) return cached = ((KeyStore.SecretKeyEntry) ks.getEntry(ALIAS, null)).getSecretKey();
        KeyGenerator g = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
        g.init(new KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build());
        return cached = g.generateKey();
    }

    static String encrypt(String plain) throws Exception {
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.ENCRYPT_MODE, key());
        byte[] iv = c.getIV();
        byte[] ct = c.doFinal(plain.getBytes(StandardCharsets.UTF_8));
        byte[] all = new byte[iv.length + ct.length];
        System.arraycopy(iv, 0, all, 0, iv.length);
        System.arraycopy(ct, 0, all, iv.length, ct.length);
        return PREFIX + Base64.encodeToString(all, Base64.NO_WRAP);
    }

    static String decrypt(String stored) throws Exception {
        byte[] all = Base64.decode(stored.substring(PREFIX.length()), Base64.NO_WRAP);
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.DECRYPT_MODE, key(), new GCMParameterSpec(128, all, 0, 12));
        return new String(c.doFinal(all, 12, all.length - 12), StandardCharsets.UTF_8);
    }

    /** 읽기. 평문으로 남아 있으면 암호화해 다시 저장. 없거나 풀 수 없으면 null (일시 오류도 null — 덮어쓸 일에는 getStrict) */
    static String get(SharedPreferences p, String name) {
        try { return getStrict(p, name); } catch (Exception e) { return null; }
    }

    /**
     * 읽기 (엄격): 값이 없으면 null, 확실히 잃었으면 Lost, 보안 저장소가 잠깐 바쁜 등 일시 오류면 그 예외.
     * 키를 새로 만들지 판단하는 곳(알림 키)에서 씀 — 일시 오류로 멀쩡한 키를 덮어쓰지 않게
     */
    static String getStrict(SharedPreferences p, String name) throws Exception {
        String v = p.getString(name, null);
        if (v == null) return null;
        if (!v.startsWith(PREFIX)) { put(p, name, v); return v; }
        try { return decrypt(v); }
        catch (javax.crypto.AEADBadTagException | java.security.UnrecoverableKeyException | IllegalArgumentException e) { throw new Lost(e); }
        catch (java.security.InvalidKeyException e) {
            if (e instanceof android.security.keystore.KeyPermanentlyInvalidatedException) throw new Lost(e);
            throw e;
        }
    }

    /** 저장 (암호화가 안 되는 폰이면 예전처럼 평문으로) */
    static void put(SharedPreferences p, String name, String value) {
        if (value == null) { p.edit().remove(name).apply(); return; }
        String v = value;
        if (!broken) {
            try { v = encrypt(value); } catch (Exception e) { broken = true; }
        }
        p.edit().putString(name, v).apply();
    }
}
