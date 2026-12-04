package com.pixelwebdev.pulse.data.settings

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.pixelwebdev.pulse.domain.LogDestination
import com.pixelwebdev.pulse.domain.ZoneMath
import java.time.LocalDate
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

data class UserSettings(
    val age: Int = ZoneMath.DEFAULT_AGE,
    val simulator: Boolean = false,
    val autoReconnect: Boolean = true,
    val reduceMotion: Boolean = false,
    val allDay: Boolean = true,
    val keepDays: Int = 0,
    val logDestination: LogDestination = LogDestination.APP,
    val treeUri: String? = null,
    val treeLabel: String? = null,
    val folderNotice: Boolean = false,
    val autoExport: Boolean = false,
    val lastAutoExport: String? = null,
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

    suspend fun setAllDay(enabled: Boolean) {
        store.edit { it[Keys.ALL_DAY] = enabled }
    }

    suspend fun setKeepDays(days: Int) {
        store.edit { it[Keys.KEEP_DAYS] = days.coerceAtLeast(0) }
    }

    suspend fun setAutoExport(enabled: Boolean) {
        store.edit { it[Keys.AUTO_EXPORT] = enabled }
    }

    suspend fun useAppStorage() {
        store.edit {
            it[Keys.LOG_DEST] = LogDestination.APP.name
            it[Keys.FOLDER_NOTICE] = false
        }
    }

    suspend fun setFolder(uri: String, label: String) {
        store.edit {
            it[Keys.LOG_DEST] = LogDestination.FOLDER.name
            it[Keys.TREE_URI] = uri
            it[Keys.TREE_LABEL] = label
            it[Keys.FOLDER_NOTICE] = false
        }
    }

    suspend fun useSavedFolder() {
        store.edit {
            it[Keys.LOG_DEST] = LogDestination.FOLDER.name
            it[Keys.FOLDER_NOTICE] = false
        }
    }

    suspend fun fallBackToAppStorage() {
        store.edit {
            it[Keys.LOG_DEST] = LogDestination.APP.name
            it[Keys.FOLDER_NOTICE] = true
        }
    }

    suspend fun setLastAutoExport(day: LocalDate) {
        store.edit { it[Keys.LAST_AUTO] = day.toString() }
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
            allDay = this[Keys.ALL_DAY] ?: true,
            keepDays = (this[Keys.KEEP_DAYS] ?: 0).coerceAtLeast(0),
            logDestination = if (this[Keys.LOG_DEST] == LogDestination.FOLDER.name) {
                LogDestination.FOLDER
            } else {
                LogDestination.APP
            },
            treeUri = this[Keys.TREE_URI]?.takeIf { it.isNotBlank() },
            treeLabel = this[Keys.TREE_LABEL]?.takeIf { it.isNotBlank() },
            folderNotice = this[Keys.FOLDER_NOTICE] ?: false,
            autoExport = this[Keys.AUTO_EXPORT] ?: false,
            lastAutoExport = this[Keys.LAST_AUTO]?.takeIf { it.isNotBlank() },
            lastName = name,
            lastAddress = address,
        )
    }

    private object Keys {
        val AGE = intPreferencesKey("age")
        val SIMULATOR = booleanPreferencesKey("simulator")
        val AUTO = booleanPreferencesKey("auto_reconnect")
        val REDUCE_MOTION = booleanPreferencesKey("reduce_motion")
        val ALL_DAY = booleanPreferencesKey("all_day")
        val KEEP_DAYS = intPreferencesKey("keep_days")
        val LOG_DEST = stringPreferencesKey("log_dest")
        val TREE_URI = stringPreferencesKey("tree_uri")
        val TREE_LABEL = stringPreferencesKey("tree_label")
        val FOLDER_NOTICE = booleanPreferencesKey("folder_notice")
        val AUTO_EXPORT = booleanPreferencesKey("auto_export")
        val LAST_AUTO = stringPreferencesKey("last_auto_export")
        val NAME = stringPreferencesKey("last_name")
        val ADDRESS = stringPreferencesKey("last_address")
    }

    companion object {
        const val MIN_AGE = 15
        const val MAX_AGE = 80
    }
}
