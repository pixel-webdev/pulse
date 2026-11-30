package com.pixelwebdev.pulse.data.settings

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.pixelwebdev.pulse.domain.ZoneMath
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

data class UserSettings(
    val age: Int = ZoneMath.DEFAULT_AGE,
    val simulator: Boolean = false,
    val autoReconnect: Boolean = true,
    val reduceMotion: Boolean = false,
    val lastName: String? = null,
    val lastAddress: String? = null,
)

private val Context.pulseStore by preferencesDataStore(name = "pulse_settings")

class SettingsStore(context: Context) {
    private val store = context.applicationContext.pulseStore

    val settings: Flow<UserSettings> = store.data
        .catch { emit(androidx.datastore.preferences.core.emptyPreferences()) }
        .map { prefs -> prefs.toSettings() }

    suspend fun current(): UserSettings = settings.first()

    suspend fun setAge(age: Int) {
        store.edit { it[Keys.AGE] = age.coerceIn(MIN_AGE, MAX_AGE) }
    }

    suspend fun setSimulator(enabled: Boolean) {
        store.edit { it[Keys.SIMULATOR] = enabled }
    }

    suspend fun setAutoReconnect(enabled: Boolean) {
        store.edit { it[Keys.AUTO] = enabled }
    }

    suspend fun setReduceMotion(enabled: Boolean) {
        store.edit { it[Keys.REDUCE_MOTION] = enabled }
    }

    suspend fun rememberDevice(name: String?, address: String) {
        store.edit {
            it[Keys.NAME] = name.orEmpty()
            it[Keys.ADDRESS] = address
        }
    }

    suspend fun forgetDevice() {
        store.edit {
            it.remove(Keys.NAME)
            it.remove(Keys.ADDRESS)
        }
    }

    private fun Preferences.toSettings(): UserSettings {
        val name = this[Keys.NAME]?.takeIf { it.isNotBlank() }
        val address = this[Keys.ADDRESS]?.takeIf { it.isNotBlank() }
        return UserSettings(
            age = (this[Keys.AGE] ?: ZoneMath.DEFAULT_AGE).coerceIn(MIN_AGE, MAX_AGE),
            simulator = this[Keys.SIMULATOR] ?: false,
            autoReconnect = this[Keys.AUTO] ?: true,
            reduceMotion = this[Keys.REDUCE_MOTION] ?: false,
            lastName = name,
            lastAddress = address,
        )
    }

    private object Keys {
        val AGE = intPreferencesKey("age")
        val SIMULATOR = booleanPreferencesKey("simulator")
        val AUTO = booleanPreferencesKey("auto_reconnect")
        val REDUCE_MOTION = booleanPreferencesKey("reduce_motion")
        val NAME = stringPreferencesKey("last_name")
        val ADDRESS = stringPreferencesKey("last_address")
    }

    companion object {
        const val MIN_AGE = 15
        const val MAX_AGE = 80
    }
}
