package com.wifiauto;

import android.content.Context;
import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;
import java.security.KeyStore;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/** Settings, with the password encrypted by a key that never leaves the phone's keystore. */
public class Store {
    private static final String ALIAS = "wifiauto_key";
    final SharedPreferences sp;

    Store(Context c) { sp = c.getSharedPreferences("wifiauto", Context.MODE_PRIVATE); }

    String user() { return sp.getString("user", ""); }
    String portal() { return sp.getString("portal", ""); }
    boolean enabled() { return sp.getBoolean("enabled", false); }
    void setEnabled(boolean b) { sp.edit().putBoolean("enabled", b).apply(); }

    void save(String user, String pass, String portal) {
        SharedPreferences.Editor e = sp.edit().putString("user", user).putString("portal", portal);
        if (pass != null && !pass.isEmpty()) e.putString("pass", encrypt(pass));
        e.apply();
    }

    boolean hasPassword() { return !sp.getString("pass", "").isEmpty(); }

    String pass() {
        String s = sp.getString("pass", "");
        if (s.isEmpty()) return "";
        try { return decrypt(s); } catch (Exception e) { return ""; }
    }

    private SecretKey key() throws Exception {
        KeyStore ks = KeyStore.getInstance("AndroidKeyStore");
        ks.load(null);
        if (ks.containsAlias(ALIAS)) return ((KeyStore.SecretKeyEntry) ks.getEntry(ALIAS, null)).getSecretKey();
        KeyGenerator kg = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
        kg.init(new KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build());
        return kg.generateKey();
    }

    private String encrypt(String plain) {
        try {
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.ENCRYPT_MODE, key());
            byte[] iv = c.getIV(), ct = c.doFinal(plain.getBytes("UTF-8"));
            return Base64.encodeToString(iv, Base64.NO_WRAP) + ":" + Base64.encodeToString(ct, Base64.NO_WRAP);
        } catch (Exception e) { throw new RuntimeException(e); }
    }

    private String decrypt(String s) throws Exception {
        String[] p = s.split(":");
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.DECRYPT_MODE, key(), new GCMParameterSpec(128, Base64.decode(p[0], Base64.NO_WRAP)));
        return new String(c.doFinal(Base64.decode(p[1], Base64.NO_WRAP)), "UTF-8");
    }

    // ---- small log kept for the screen
    synchronized void log(String line) {
        String t = new SimpleDateFormat("dd MMM HH:mm:ss", Locale.US).format(new Date());
        String old = sp.getString("log", "");
        String all = t + "  " + line + "\n" + old;
        if (all.length() > 6000) all = all.substring(0, 6000);
        sp.edit().putString("log", all).apply();
    }
    String logText() { return sp.getString("log", ""); }
    void clearLog() { sp.edit().putString("log", "").apply(); }

    void setStatus(String s) { sp.edit().putString("status", s).apply(); }
    String status() { return sp.getString("status", "Not running"); }
}
