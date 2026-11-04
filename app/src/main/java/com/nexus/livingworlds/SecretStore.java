package com.nexus.livingworlds;

import android.database.sqlite.SQLiteDatabase;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;

import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.util.Base64;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/** Хранилище секретов (API-ключей). Ключи никогда не передаются в WebView и не попадают в экспорт и логи. */
public interface SecretStore {
    void put(String id, String secret) throws Exception;
    String get(String id) throws Exception;   // null, если нет
    boolean has(String id);
    void delete(String id);

    /** Шифрует AES-GCM ключом из Android Keystore; шифртекст лежит в таблице secrets. */
    final class Keystore implements SecretStore {
        private static final String ALIAS = "nexus_secret_key";
        private final NexusDb helper;

        public Keystore(NexusDb helper) { this.helper = helper; }

        private SecretKey key() throws Exception {
            KeyStore ks = KeyStore.getInstance("AndroidKeyStore");
            ks.load(null);
            if (!ks.containsAlias(ALIAS)) {
                KeyGenerator kg = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
                kg.init(new KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                        .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                        .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                        .setKeySize(256).build());
                return kg.generateKey();
            }
            return (SecretKey) ks.getKey(ALIAS, null);
        }

        @Override
        public void put(String id, String secret) throws Exception {
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.ENCRYPT_MODE, key());
            byte[] ct = c.doFinal(secret.getBytes(StandardCharsets.UTF_8));
            String blob = Base64.getEncoder().encodeToString(c.getIV()) + ":" + Base64.getEncoder().encodeToString(ct);
            helper.getWritableDatabase().execSQL("INSERT OR REPLACE INTO secrets(id,blob) VALUES(?,?)", new Object[]{id, blob});
        }

        @Override
        public String get(String id) throws Exception {
            SQLiteDatabase db = helper.getWritableDatabase();
            String blob = null;
            try (android.database.Cursor cur = db.rawQuery("SELECT blob FROM secrets WHERE id=?", new String[]{id})) {
                if (cur.moveToFirst()) blob = cur.getString(0);
            }
            if (blob == null) return null;
            String[] p = blob.split(":");
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.DECRYPT_MODE, key(), new GCMParameterSpec(128, Base64.getDecoder().decode(p[0])));
            return new String(c.doFinal(Base64.getDecoder().decode(p[1])), StandardCharsets.UTF_8);
        }

        @Override
        public boolean has(String id) {
            return Q.count(helper.getWritableDatabase(), "SELECT COUNT(*) FROM secrets WHERE id=?", id) > 0;
        }

        @Override
        public void delete(String id) {
            helper.getWritableDatabase().delete("secrets", "id=?", new String[]{id});
        }
    }
}
