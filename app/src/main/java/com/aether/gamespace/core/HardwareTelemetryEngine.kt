package com.aether.gamespace.core

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File
import java.net.InetSocketAddress
import java.net.Socket

data class TelemetrySnapshot(
    val fps: Int? = null, // Null when neither Shizuku nor Root is active
    val batteryTempC: Float = 0f,
    val batteryPercent: Int = 0,
    val batteryWattage: Float = 0f,
    val isCharging: Boolean = false,
    val freeRamGb: Float = 0f,
    val usedRamGb: Float = 0f,
    val totalRamGb: Float = 0f,
    val ramUsedPercent: Int = 0,
    val cpuFreqMhz: Int = 0,
    val cpuLoadPercent: Int = 0,
    val pingMs: Int = -1,
    val thermalStatusLabel: String = "NOMINAL",
    val fpsHistory: List<Float> = emptyList()
)

class HardwareTelemetryEngine(private val context: Context) {

    private val _snapshot = MutableStateFlow(TelemetrySnapshot())
    val snapshot: StateFlow<TelemetrySnapshot> = _snapshot.asStateFlow()

    private val scope = CoroutineScope(Dispatchers.IO)
    private var pollingJob: Job? = null
    private val fpsRing = ArrayDeque<Float>(40)

    fun startPolling(intervalMs: Long = 1000L) {
        if (pollingJob?.isActive == true) return
        pollingJob = scope.launch {
            var tick = 0
            while (isActive) {
                val battery = readBatteryMetrics()
                val ram = readRamMetrics()
                val (cpuMhz, cpuPct) = readCpuFreqAndLoad()
                val thermal = readThermalLabel()
                val fps = if (PrivilegeManager.tier.value != PrivilegeTier.STANDARD) {
                    readSurfaceFlingerFps()
                } else null

                if (fps != null) {
                    if (fpsRing.size >= 40) fpsRing.removeFirst()
                    fpsRing.addLast(fps.toFloat())
                }

                // Measure network ping every 3rd tick to save battery & bandwidth
                val ping = if (tick % 3 == 0) measureTcpPingMs() else _snapshot.value.pingMs
                tick++

                val usedGb = (ram.second - ram.first).coerceAtLeast(0f)
                val ramPct = if (ram.second > 0f) ((usedGb / ram.second) * 100).toInt().coerceIn(0, 100) else 0

                _snapshot.value = TelemetrySnapshot(
                    fps = fps,
                    batteryTempC = battery.tempC,
                    batteryPercent = battery.percent,
                    batteryWattage = battery.watts,
                    isCharging = battery.isCharging,
                    freeRamGb = ram.first,
                    usedRamGb = usedGb,
                    totalRamGb = ram.second,
                    ramUsedPercent = ramPct,
                    cpuFreqMhz = cpuMhz,
                    cpuLoadPercent = cpuPct,
                    pingMs = ping,
                    thermalStatusLabel = thermal,
                    fpsHistory = fpsRing.toList()
                )
                delay(intervalMs)
            }
        }
    }

    fun stopPolling() {
        pollingJob?.cancel()
        pollingJob = null
    }

    private data class BatteryReading(
        val tempC: Float,
        val percent: Int,
        val watts: Float,
        val isCharging: Boolean
    )

    private fun readBatteryMetrics(): BatteryReading {
        val intent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val tempTenths = intent?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) ?: 0
        val level = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, 0) ?: 0
        val scale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        val voltageMv = intent?.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0) ?: 0
        val status = intent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val isCharging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
                status == BatteryManager.BATTERY_STATUS_FULL

        val bm = context.getSystemService(Context.BATTERY_SERVICE) as BatteryManager
        val currentUa = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW)
        val watts = kotlin.math.abs((currentUa / 1_000_000f) * (voltageMv / 1000f))

        return BatteryReading(
            tempC = tempTenths / 10f,
            percent = if (scale > 0) (level * 100) / scale else 0,
            watts = watts,
            isCharging = isCharging
        )
    }

    private fun readRamMetrics(): Pair<Float, Float> {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val info = ActivityManager.MemoryInfo()
        am.getMemoryInfo(info)
        val freeGb = info.availMem / (1024f * 1024f * 1024f)
        val totalGb = info.totalMem / (1024f * 1024f * 1024f)
        return freeGb to totalGb
    }

    private fun readCpuFreqAndLoad(): Pair<Int, Int> {
        var curSum = 0L
        var maxSum = 0L
        var maxCurKhz = 0
        for (core in 0..7) {
            val curFile = File("/sys/devices/system/cpu/cpu$core/cpufreq/scaling_cur_freq")
            val maxFile = File("/sys/devices/system/cpu/cpu$core/cpufreq/cpuinfo_max_freq")
            if (curFile.canRead()) {
                val cur = curFile.readText().trim().toIntOrNull() ?: 0
                val max = if (maxFile.canRead()) maxFile.readText().trim().toIntOrNull() ?: cur else cur
                if (cur > maxCurKhz) maxCurKhz = cur
                curSum += cur
                maxSum += max
            }
        }
        val loadPct = if (maxSum > 0L) ((curSum * 100L) / maxSum).toInt().coerceIn(5, 100) else 0
        return (maxCurKhz / 1000) to loadPct
    }

    private fun readThermalLabel(): String {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return "NOMINAL"
        val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        return when (pm.currentThermalStatus) {
            PowerManager.THERMAL_STATUS_NONE,
            PowerManager.THERMAL_STATUS_LIGHT -> "COOL"
            PowerManager.THERMAL_STATUS_MODERATE -> "WARM"
            PowerManager.THERMAL_STATUS_SEVERE -> "HOT"
            PowerManager.THERMAL_STATUS_CRITICAL,
            PowerManager.THERMAL_STATUS_EMERGENCY,
            PowerManager.THERMAL_STATUS_SHUTDOWN -> "CRITICAL"
            else -> "NOMINAL"
        }
    }

    private suspend fun readSurfaceFlingerFps(): Int? {
        // Queries SurfaceFlinger timestats or display refresh via Shizuku/Root
        val res = PrivilegeManager.execPrivileged("dumpsys SurfaceFlinger --timestats -dump | grep -m 1 'averageFPS'")
        if (res.success && res.stdout.isNotBlank()) {
            val match = Regex("([0-9]+\\.?[0-9]*)").find(res.stdout)
            val parsed = match?.groupValues?.getOrNull(1)?.toFloatOrNull()
            if (parsed != null && parsed > 0f) return parsed.toInt()
        }
        return null
    }

    private fun measureTcpPingMs(): Int {
        return try {
            val start = System.nanoTime()
            Socket().use { socket ->
                socket.connect(InetSocketAddress("1.1.1.1", 443), 1200)
            }
            ((System.nanoTime() - start) / 1_000_000L).toInt()
        } catch (_: Throwable) {
            -1
        }
    }
}
