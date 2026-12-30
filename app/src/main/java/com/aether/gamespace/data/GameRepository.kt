package com.aether.gamespace.data

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.aether.gamespace.core.PerformanceMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

private val Context.aetherStore by preferencesDataStore(name = "aether_game_profiles")

data class InstalledGame(
    val packageName: String,
    val name: String,
    val icon: Drawable?,
    val launchIntent: Intent?
)

data class GameProfile(
    val packageName: String,
    val mode: PerformanceMode = PerformanceMode.BEAST,
    val dndEnabled: Boolean = true,
    val brightnessLock: Boolean = true,
    val brightnessPercent: Int = 85,
    val crosshairEnabled: Boolean = false,
    val bypassCharging: Boolean = false
)

class GameRepository(private val context: Context) {

    private val customPackagesKey = stringSetPreferencesKey("custom_game_packages")

    suspend fun scanInstalledGames(): List<InstalledGame> = withContext(Dispatchers.IO) {
        val pm = context.packageManager
        val customSet = context.aetherStore.data.first()[customPackagesKey] ?: emptySet()
        val apps = pm.getInstalledApplications(PackageManager.GET_META_DATA)

        apps.filter { app ->
            val launch = pm.getLaunchIntentForPackage(app.packageName) != null
            val isCategoryGame = app.category == ApplicationInfo.CATEGORY_GAME
            val isCustom = app.packageName in customSet
            val isNotSelf = app.packageName != context.packageName
            launch && isNotSelf && (isCategoryGame || isCustom)
        }.map { app ->
            InstalledGame(
                packageName = app.packageName,
                name = pm.getApplicationLabel(app).toString(),
                icon = runCatching { pm.getApplicationIcon(app) }.getOrNull(),
                launchIntent = pm.getLaunchIntentForPackage(app.packageName)
            )
        }.sortedBy { it.name.lowercase() }
    }

    suspend fun scanAllLaunchableApps(): List<InstalledGame> = withContext(Dispatchers.IO) {
        val pm = context.packageManager
        val apps = pm.getInstalledApplications(PackageManager.GET_META_DATA)
        apps.filter { app ->
            app.packageName != context.packageName &&
                pm.getLaunchIntentForPackage(app.packageName) != null
        }.map { app ->
            InstalledGame(
                packageName = app.packageName,
                name = pm.getApplicationLabel(app).toString(),
                icon = runCatching { pm.getApplicationIcon(app) }.getOrNull(),
                launchIntent = pm.getLaunchIntentForPackage(app.packageName)
            )
        }.sortedBy { it.name.lowercase() }
    }

    suspend fun addCustomGame(packageName: String) {
        context.aetherStore.edit { prefs ->
            val current = prefs[customPackagesKey] ?: emptySet()
            prefs[customPackagesKey] = current + packageName
        }
    }

    fun observeProfile(packageName: String): Flow<GameProfile> {
        return context.aetherStore.data.map { prefs ->
            val modeName = prefs[stringPreferencesKey("mode_$packageName")] ?: PerformanceMode.BEAST.name
            GameProfile(
                packageName = packageName,
                mode = runCatching { PerformanceMode.valueOf(modeName) }.getOrDefault(PerformanceMode.BEAST),
                dndEnabled = prefs[booleanPreferencesKey("dnd_$packageName")] ?: true,
                brightnessLock = prefs[booleanPreferencesKey("lux_lock_$packageName")] ?: true,
                brightnessPercent = prefs[intPreferencesKey("lux_val_$packageName")] ?: 85,
                crosshairEnabled = prefs[booleanPreferencesKey("ch_$packageName")] ?: false,
                bypassCharging = prefs[booleanPreferencesKey("bypass_$packageName")] ?: false
            )
        }
    }

    suspend fun saveProfile(profile: GameProfile) {
        val pkg = profile.packageName
        context.aetherStore.edit { prefs ->
            prefs[stringPreferencesKey("mode_$pkg")] = profile.mode.name
            prefs[booleanPreferencesKey("dnd_$pkg")] = profile.dndEnabled
            prefs[booleanPreferencesKey("lux_lock_$pkg")] = profile.brightnessLock
            prefs[intPreferencesKey("lux_val_$pkg")] = profile.brightnessPercent
            prefs[booleanPreferencesKey("ch_$pkg")] = profile.crosshairEnabled
            prefs[booleanPreferencesKey("bypass_$pkg")] = profile.bypassCharging
        }
    }
}
