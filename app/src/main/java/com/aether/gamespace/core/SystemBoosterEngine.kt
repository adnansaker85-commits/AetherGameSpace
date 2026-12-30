package com.aether.gamespace.core

import android.app.ActivityManager
import android.app.GameManager
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import android.provider.Settings

enum class PerformanceMode(val label: String, val shortTag: String) {
    ECO("Eco Endurance", "ECO 60"),
    BALANCED("Balanced Sync", "BALANCED"),
    BEAST("X-Beast Turbo", "X-BEAST")
}

class SystemBoosterEngine(private val context: Context) {

    private val bypassNodes = listOf(
        "/sys/class/power_supply/battery/input_suspend",
        "/sys/class/power_supply/battery/charging_enabled",
        "/sys/class/power_supply/battery/bypass_charging",
        "/sys/devices/platform/charger/bypass_charger"
    )

    suspend fun applyPerformanceMode(mode: PerformanceMode, packageName: String? = null): String {
        val tier = PrivilegeManager.tier.value

        // 1. Android 13+ Native GameManager API when privileged
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && packageName != null && tier != PrivilegeTier.STANDARD) {
            val gameModeInt = when (mode) {
                PerformanceMode.ECO -> GameManager.GAME_MODE_BATTERY
                PerformanceMode.BALANCED -> GameManager.GAME_MODE_STANDARD
                PerformanceMode.BEAST -> GameManager.GAME_MODE_PERFORMANCE
            }
            PrivilegeManager.execPrivileged("cmd game mode $gameModeInt $packageName")
        }

        // 2. Fixed Performance Mode (Android 11+ Power HAL hint via Shizuku/Root)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && tier != PrivilegeTier.STANDARD) {
            val fixedPerf = mode == PerformanceMode.BEAST
            PrivilegeManager.execPrivileged("cmd power set-fixed-performance-mode-enabled $fixedPerf")
        }

        return "${mode.label} applied (${tier.name})"
    }

    fun setDndEnabled(enabled: Boolean): Boolean {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (!nm.isNotificationPolicyAccessGranted) return false
        nm.setInterruptionFilter(
            if (enabled) NotificationManager.INTERRUPTION_FILTER_PRIORITY
            else NotificationManager.INTERRUPTION_FILTER_ALL
        )
        return true
    }

    fun isDndPermissionGranted(): Boolean {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        return nm.isNotificationPolicyAccessGranted
    }

    fun setBrightnessLock(enabled: Boolean, brightnessPercent: Int = 85): Boolean {
        if (!Settings.System.canWrite(context)) return false
        val resolver = context.contentResolver
        Settings.System.putInt(
            resolver,
            Settings.System.SCREEN_BRIGHTNESS_MODE,
            if (enabled) Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL
            else Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC
        )
        if (enabled) {
            val raw = ((brightnessPercent.coerceIn(10, 100) / 100f) * 255).toInt()
            Settings.System.putInt(resolver, Settings.System.SCREEN_BRIGHTNESS, raw)
        }
        return true
    }

    fun setRotationLock(locked: Boolean): Boolean {
        if (!Settings.System.canWrite(context)) return false
        Settings.System.putInt(
            context.contentResolver,
            Settings.System.ACCELEROMETER_ROTATION,
            if (locked) 0 else 1
        )
        return true
    }

    suspend fun trimBackgroundProcesses(excludePackage: String? = null): Int {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val pm = context.packageManager
        val apps = pm.getInstalledApplications(0)
        var count = 0
        for (app in apps) {
            if (app.packageName != context.packageName && app.packageName != excludePackage) {
                am.killBackgroundProcesses(app.packageName)
                count++
            }
        }
        if (PrivilegeManager.tier.value != PrivilegeTier.STANDARD) {
            PrivilegeManager.execPrivileged("am kill-all")
        }
        return count
    }

    /**
     * Attempts real kernel-level Bypass Charging (Charge Separation) via Root/Shizuku.
     * Returns true if a supported sysfs node was found and toggled.
     */
    suspend fun setBypassCharging(enabled: Boolean): Pair<Boolean, String> {
        if (PrivilegeManager.tier.value == PrivilegeTier.STANDARD) {
            return false to "Needs Root or Shizuku for Charge Separation"
        }
        for (node in bypassNodes) {
            val check = PrivilegeManager.execPrivileged("[ -f $node ] && echo FOUND")
            if (check.stdout.contains("FOUND")) {
                val targetVal = if (node.endsWith("charging_enabled")) {
                    if (enabled) "0" else "1"
                } else {
                    if (enabled) "1" else "0"
                }
                val writeRes = PrivilegeManager.execPrivileged("echo $targetVal > $node")
                if (writeRes.success) {
                    return true to if (enabled) "Bypass Charging Active" else "Normal Charging Restored"
                }
            }
        }
        return false to "Kernel node unsupported on this device"
    }
}
