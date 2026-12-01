package com.example.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.ui.theme.ThemeMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.themeDataStore by preferencesDataStore(name = "stockline_prefs")

data class DeviceScheduleStatus(
    val enabled: Boolean = false,
    val businessId: String = "",
    val lastRunEpochMillis: Long = 0L,
    val lastStatus: String = "Not scheduled",
    val lastFileName: String = ""
)

class ThemePreferences(private val context: Context) {
    private val themeKey = stringPreferencesKey("theme_mode")
    private val deviceBackupEnabledKey = booleanPreferencesKey("device_backup_enabled")
    private val deviceBackupBizKey = stringPreferencesKey("device_backup_business_id")
    private val deviceBackupLastRunKey = longPreferencesKey("device_backup_last_run_ms")
    private val deviceBackupLastStatusKey = stringPreferencesKey("device_backup_last_status")
    private val deviceBackupLastFileKey = stringPreferencesKey("device_backup_last_file")

    val themeMode: Flow<ThemeMode> = context.themeDataStore.data.map { prefs ->
        val raw = prefs[themeKey] ?: ThemeMode.SYSTEM.name
        ThemeMode.entries.firstOrNull { it.name == raw } ?: ThemeMode.SYSTEM
    }

    val deviceBackupStatus: Flow<DeviceScheduleStatus> = context.themeDataStore.data.map { prefs ->
        DeviceScheduleStatus(
            enabled = prefs[deviceBackupEnabledKey] ?: false,
            businessId = prefs[deviceBackupBizKey] ?: "",
            lastRunEpochMillis = prefs[deviceBackupLastRunKey] ?: 0L,
            lastStatus = prefs[deviceBackupLastStatusKey] ?: "Not scheduled",
            lastFileName = prefs[deviceBackupLastFileKey] ?: ""
        )
    }

    suspend fun setThemeMode(mode: ThemeMode) {
        context.themeDataStore.edit { prefs ->
            prefs[themeKey] = mode.name
        }
    }

    suspend fun setDeviceBackupSchedule(enabled: Boolean, businessId: String) {
        context.themeDataStore.edit { prefs ->
            prefs[deviceBackupEnabledKey] = enabled
            prefs[deviceBackupBizKey] = businessId
            if (!enabled) {
                prefs[deviceBackupLastStatusKey] = "Paused (this device only)"
            }
        }
    }

    suspend fun recordDeviceBackupRun(status: String, fileName: String) {
        context.themeDataStore.edit { prefs ->
            prefs[deviceBackupLastRunKey] = System.currentTimeMillis()
            prefs[deviceBackupLastStatusKey] = status
            prefs[deviceBackupLastFileKey] = fileName
        }
    }
}
