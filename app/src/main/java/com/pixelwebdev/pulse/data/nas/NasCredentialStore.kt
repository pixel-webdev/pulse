package com.pixelwebdev.pulse.data.nas

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

/**
 * Username, password, and domain live in encrypted preferences backed by the
 * Android keystore. They are not written to the log database or to ordinary settings.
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

    private val prefs: SharedPreferences by lazy {
        val key = MasterKey.Builder(appContext)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()
        EncryptedSharedPreferences.create(
            appContext,
            FILE,
            key,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
        )
    }

    fun read(): NasSecrets = NasSecrets(
        username = prefs.getString(USER, "").orEmpty(),
        password = prefs.getString(PASS, "").orEmpty(),
        domain = prefs.getString(DOMAIN, "").orEmpty(),
    )

    fun write(username: String? = null, password: String? = null, domain: String? = null) {
        prefs.edit().apply {
            if (username != null) putString(USER, username)
            if (password != null) putString(PASS, password)
            if (domain != null) putString(DOMAIN, domain)
        }.apply()
    }

    private companion object {
        const val FILE = "pulse_nas_secrets"
        const val USER = "u"
        const val PASS = "p"
        const val DOMAIN = "d"
    }
}
