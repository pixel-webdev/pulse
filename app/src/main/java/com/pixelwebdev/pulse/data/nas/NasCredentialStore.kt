package com.pixelwebdev.pulse.data.nas

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Username, password, and domain are encrypted with an AES-GCM key that never
 * leaves the Android keystore. An older EncryptedSharedPreferences file is
 * read once and copied into this store.
 */
class NasSecrets(
    val username: String = "",
    val password: String = "",
    val domain: String = "",
) {
    override fun toString(): String = "NasSecrets"
}

class NasCredentialStore(context: Context) {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun read(): NasSecrets {
        migrateLegacy()
        return NasSecrets(
            username = decrypt(USER),
            password = decrypt(PASS),
            domain = decrypt(DOMAIN),
        )
    }

    fun hasPassword(): Boolean {
        migrateLegacy()
        return prefs.getString(ct(PASS), null)?.isNotEmpty() == true
    }

    fun readIdentity(): Pair<String, String> {
        migrateLegacy()
        return decrypt(USER) to decrypt(DOMAIN)
    }

    fun clearPassword() {
        migrateLegacy()
        prefs.edit().remove(iv(PASS)).remove(ct(PASS)).apply()
    }

    fun write(username: String? = null, password: String? = null, domain: String? = null) {
        migrateLegacy()
        prefs.edit().apply {
            if (username != null) putEncrypted(this, USER, username)
            if (password != null) putEncrypted(this, PASS, password)
            if (domain != null) putEncrypted(this, DOMAIN, domain)
        }.apply()
    }

    /** Synchronized so two callers cannot both migrate or both delete the old master key. */
    @Synchronized
    private fun migrateLegacy() {
        if (prefs.getBoolean(MIGRATED, false)) return
        val legacyFile = File(appContext.applicationInfo.dataDir, "shared_prefs/$LEGACY.xml")
        if (!legacyFile.exists()) {
            // Nothing to copy. Mark it done, then drop any master key an older build left behind.
            prefs.edit().putBoolean(MIGRATED, true).apply()
            deleteLegacyMasterKey()
            return
        }
        val copied = runCatching {
            val key = MasterKey.Builder(appContext)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .build()
            val legacy = EncryptedSharedPreferences.create(
                appContext,
                LEGACY,
                key,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
            )
            val editor = prefs.edit()
            putEncrypted(editor, USER, legacy.getString("u", "").orEmpty())
            putEncrypted(editor, PASS, legacy.getString("p", "").orEmpty())
            putEncrypted(editor, DOMAIN, legacy.getString("d", "").orEmpty())
            editor.apply()
            legacy.edit().clear().apply()
            true
        }.getOrDefault(false)
        if (!copied) return
        appContext.deleteSharedPreferences(LEGACY)
        prefs.edit().putBoolean(MIGRATED, true).apply()
        deleteLegacyMasterKey()
    }

    /** The old EncryptedSharedPreferences master key is unused after the copy. Called once, right after MIGRATED is set. */
    private fun deleteLegacyMasterKey() {
        runCatching {
            val store = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
            val alias = MasterKey.DEFAULT_MASTER_KEY_ALIAS
            if (store.containsAlias(alias)) store.deleteEntry(alias)
        }
    }

    private fun decrypt(name: String): String {
        val iv = prefs.getString(iv(name), null) ?: return ""
        val ct = prefs.getString(ct(name), null) ?: return ""
        if (iv.isEmpty() || ct.isEmpty()) return ""
        return runCatching {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            val spec = GCMParameterSpec(128, Base64.decode(iv, Base64.NO_WRAP))
            cipher.init(Cipher.DECRYPT_MODE, secretKey(), spec)
            String(cipher.doFinal(Base64.decode(ct, Base64.NO_WRAP)), Charsets.UTF_8)
        }.getOrDefault("")
    }

    private fun putEncrypted(editor: SharedPreferences.Editor, name: String, value: String) {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, secretKey())
        editor.putString(iv(name), Base64.encodeToString(cipher.iv, Base64.NO_WRAP))
        editor.putString(ct(name), Base64.encodeToString(cipher.doFinal(value.toByteArray(Charsets.UTF_8)), Base64.NO_WRAP))
    }

    private fun secretKey(): SecretKey {
        val store = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        (store.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        generator.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .setRandomizedEncryptionRequired(true)
                .build(),
        )
        return generator.generateKey()
    }

    private fun iv(name: String) = "${name}_iv"
    private fun ct(name: String) = "${name}_ct"

    private companion object {
        const val FILE = "pulse_nas_keystore"
        const val LEGACY = "pulse_nas_secrets"
        const val MIGRATED = "migrated"
        const val USER = "user"
        const val PASS = "pass"
        const val DOMAIN = "domain"
        const val ALIAS = "pulse_nas_aes"
        const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
    }
}
