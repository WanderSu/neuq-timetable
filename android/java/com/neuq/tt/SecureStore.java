package com.neuq.tt;

import android.content.Context;
import android.content.SharedPreferences;
import android.security.KeyPairGeneratorSpec;
import android.util.Base64;

import java.math.BigInteger;
import java.nio.charset.Charset;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.KeyStore;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.util.Calendar;
import java.util.concurrent.ConcurrentHashMap;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.security.auth.x500.X500Principal;

/**
 * 敏感小数据的本机加密存储：RSA 密钥在 Android Keystore，AES 会话密钥每次随机生成，
 * 只有被 RSA 包装后的 AES key 和 AES-GCM 密文写入 SharedPreferences。
 * 兼容 minSdk 21；加密失败绝不降级写明文。
 */
public final class SecureStore {
    private static final String PREF = "neuq_secure";
    private static final String ALIAS = "neuq_secure_v1";
    private static final Charset UTF8 = Charset.forName("UTF-8");
    private static final ConcurrentHashMap<String, String> MEM = new ConcurrentHashMap<>();

    private SecureStore() {}

    public static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences(PREF, Context.MODE_PRIVATE);
    }

    public static String getString(Context c, String key) {
        String payload = prefs(c).getString(key, "");
        if (payload == null || payload.length() == 0) return "";
        try {
            byte[] all = Base64.decode(payload, Base64.NO_WRAP);
            int ivLen = all[0] & 0xff;
            int wrapLen = ((all[1] & 0xff) << 8) | (all[2] & 0xff);
            byte[] wrapped = new byte[wrapLen];
            byte[] iv = new byte[ivLen];
            byte[] ct = new byte[all.length - 3 - wrapLen - ivLen];
            System.arraycopy(all, 3, wrapped, 0, wrapLen);
            System.arraycopy(all, 3 + wrapLen, iv, 0, ivLen);
            System.arraycopy(all, 3 + wrapLen + ivLen, ct, 0, ct.length);

            Cipher rsa = Cipher.getInstance("RSA/ECB/PKCS1Padding");
            rsa.init(Cipher.DECRYPT_MODE, privateKey(c));
            byte[] rawAes = rsa.doFinal(wrapped);
            SecretKey aes = new javax.crypto.spec.SecretKeySpec(rawAes, "AES");

            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, aes, new GCMParameterSpec(128, iv));
            return new String(cipher.doFinal(ct), UTF8);
        } catch (Exception e) {
            /* 密钥被系统清除、备份恢复后密钥不匹配等：删除不可解密的密文，不崩溃。 */
            prefs(c).edit().remove(key).apply();
            return "";
        }
    }

    public static boolean putString(Context c, String key, String value) {
        try {
            KeyGenerator kg = KeyGenerator.getInstance("AES");
            kg.init(128);
            SecretKey aes = kg.generateKey();
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, aes);
            byte[] iv = cipher.getIV();
            byte[] ct = cipher.doFinal(value.getBytes(UTF8));

            Cipher rsa = Cipher.getInstance("RSA/ECB/PKCS1Padding");
            rsa.init(Cipher.ENCRYPT_MODE, publicKey(c));
            byte[] wrapped = rsa.doFinal(aes.getEncoded());

            byte[] all = new byte[3 + wrapped.length + iv.length + ct.length];
            all[0] = (byte) iv.length;
            all[1] = (byte) ((wrapped.length >> 8) & 0xff);
            all[2] = (byte) (wrapped.length & 0xff);
            System.arraycopy(wrapped, 0, all, 3, wrapped.length);
            System.arraycopy(iv, 0, all, 3 + wrapped.length, iv.length);
            System.arraycopy(ct, 0, all, 3 + wrapped.length + iv.length, ct.length);
            prefs(c).edit().putString(key, Base64.encodeToString(all, Base64.NO_WRAP)).apply();
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    public static void remove(Context c, String key) {
        MEM.remove(key);
        prefs(c).edit().remove(key).apply();
    }

    /**
     * 删除并同步确认结果。清理旧凭据时不能只看 apply() 已排队就当作成功。
     * 不读取 key 的内容，只判断删除是否落盘。
     */
    public static boolean removeChecked(Context c, String key) {
        MEM.remove(key);
        boolean committed = prefs(c).edit().remove(key).commit();
        return committed && !prefs(c).contains(key);
    }

    public static boolean has(Context c, String key) {
        return getString(c, key).length() > 0;
    }

    public static void clear(Context c) {
        MEM.clear();
        prefs(c).edit().clear().apply();
        try {
            KeyStore ks = KeyStore.getInstance("AndroidKeyStore");
            ks.load(null);
            if (ks.containsAlias(ALIAS)) ks.deleteEntry(ALIAS);
        } catch (Exception ignored) {}
    }

    private static KeyPair keyPair(Context c) throws Exception {
        KeyStore ks = KeyStore.getInstance("AndroidKeyStore");
        ks.load(null);
        if (ks.containsAlias(ALIAS)) {
            KeyStore.PrivateKeyEntry e = (KeyStore.PrivateKeyEntry) ks.getEntry(ALIAS, null);
            return new KeyPair(e.getCertificate().getPublicKey(), e.getPrivateKey());
        }
        Calendar start = Calendar.getInstance();
        Calendar end = Calendar.getInstance();
        end.add(Calendar.YEAR, 20);
        KeyPairGeneratorSpec spec = new KeyPairGeneratorSpec.Builder(c)
            .setAlias(ALIAS)
            .setKeySize(2048)
            .setSubject(new X500Principal("CN=NEUQ Secure Store"))
            .setSerialNumber(BigInteger.valueOf(1))
            .setStartDate(start.getTime())
            .setEndDate(end.getTime())
            .build();
        KeyPairGenerator kg = KeyPairGenerator.getInstance("RSA", "AndroidKeyStore");
        kg.initialize(spec);
        return kg.generateKeyPair();
    }

    private static PublicKey publicKey(Context c) throws Exception {
        return keyPair(c).getPublic();
    }

    private static PrivateKey privateKey(Context c) throws Exception {
        return keyPair(c).getPrivate();
    }
}
