package com.aether.gamespace.overlay

import android.app.Notification
import android.content.Intent
import android.graphics.PixelFormat
import android.view.Gravity
import android.view.WindowManager
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.NotificationCompat
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.aether.gamespace.AetherApplication
import com.aether.gamespace.core.HardwareTelemetryEngine
import com.aether.gamespace.core.PerformanceMode
import com.aether.gamespace.core.PrivilegeManager
import com.aether.gamespace.core.SystemBoosterEngine
import com.aether.gamespace.core.TelemetrySnapshot
import com.aether.gamespace.ui.components.LiveOscilloscopeGraph
import com.aether.gamespace.ui.theme.AetherColors
import kotlinx.coroutines.launch

private enum class HudTab(val icon: ImageVector) {
    HOME(Icons.Outlined.Home),
    POWER(Icons.Outlined.Bolt),
    OVERLAY(Icons.Outlined.Visibility),
    ANALYTICS(Icons.Outlined.BarChart),
    SETTINGS(Icons.Outlined.Tune)
}

class GameHudOverlayService : LifecycleService(), ViewModelStoreOwner, SavedStateRegistryOwner {

    companion object {
        const val ACTION_SHOW = "com.aether.gamespace.HUD_SHOW"
        const val ACTION_HIDE = "com.aether.gamespace.HUD_HIDE"
        const val EXTRA_GAME_NAME = "game_name"
        const val EXTRA_PACKAGE = "game_pkg"
    }

    private lateinit var windowManager: WindowManager
    private lateinit var telemetryEngine: HardwareTelemetryEngine
    private lateinit var boosterEngine: SystemBoosterEngine

    private var hudComposeView: ComposeView? = null
    private var crosshairView: ComposeView? = null
    private var miniMeterView: ComposeView? = null

    private val store = ViewModelStore()
    override val viewModelStore: ViewModelStore get() = store

    private val savedStateController = SavedStateRegistryController.create(this)
    override val savedStateRegistry: SavedStateRegistry get() = savedStateController.savedStateRegistry

    private val activeGameName = mutableStateOf("GAME SESSION")
    private val activePackage = mutableStateOf<String?>(null)
    private val crosshairVisible = mutableStateOf(false)
    private val fpsCounterVisible = mutableStateOf(true)
    private val pingMeterVisible = mutableStateOf(true)
    private val compactModeEnabled = mutableStateOf(false)

    override fun onCreate() {
        super.onCreate()
        savedStateController.performRestore(null)
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        telemetryEngine = HardwareTelemetryEngine(this)
        boosterEngine = SystemBoosterEngine(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        when (intent?.action) {
            ACTION_HIDE -> {
                removeOverlays()
                stopSelf()
            }
            else -> {
                activeGameName.value = intent?.getStringExtra(EXTRA_GAME_NAME) ?: "GAME SESSION"
                activePackage.value = intent?.getStringExtra(EXTRA_PACKAGE)
                startForeground(101, buildNotification())
                telemetryEngine.startPolling(1000L)
                attachHudOverlay()
                syncMiniMeterOverlay()
            }
        }
        return START_STICKY
    }

    private fun attachHudOverlay() {
        if (hudComposeView != null) return

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.START or Gravity.CENTER_VERTICAL
        }

        val view = ComposeView(this).apply {
            setViewTreeLifecycleOwner(this@GameHudOverlayService)
            setViewTreeViewModelStoreOwner(this@GameHudOverlayService)
            setViewTreeSavedStateRegistryOwner(this@GameHudOverlayService)
            setContent { WhiteCubeControlPanel() }
        }
        hudComposeView = view
        windowManager.addView(view, params)
    }

    private fun syncMiniMeterOverlay() {
        val shouldShow = fpsCounterVisible.value || pingMeterVisible.value
        if (shouldShow && miniMeterView == null) {
            val params = WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
                y = 14
            }
            val view = ComposeView(this).apply {
                setViewTreeLifecycleOwner(this@GameHudOverlayService)
                setViewTreeViewModelStoreOwner(this@GameHudOverlayService)
                setViewTreeSavedStateRegistryOwner(this@GameHudOverlayService)
                setContent {
                    val t by telemetryEngine.snapshot.collectAsState()
                    Row(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.88f))
                            .border(1.dp, AetherColors.BorderHairline, CircleShape)
                            .padding(horizontal = 12.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(modifier = Modifier.size(6.dp).clip(CircleShape).background(AetherColors.EmeraldNominal))
                        if (fpsCounterVisible.value) {
                            Text(
                                text = "${t.fps ?: "--"} FPS",
                                fontSize = 11.sp,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                color = AetherColors.InkPrimary
                            )
                        }
                        if (pingMeterVisible.value) {
                            Text(
                                text = if (t.pingMs >= 0) "${t.pingMs}ms" else "--ms",
                                fontSize = 11.sp,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                color = AetherColors.PrecisionBlue
                            )
                        }
                        Text(
                            text = "${"%.0f".format(t.batteryTempC)}°C",
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            color = AetherColors.InkSecondary
                        )
                    }
                }
            }
            miniMeterView = view
            windowManager.addView(view, params)
        } else if (!shouldShow && miniMeterView != null) {
            runCatching { windowManager.removeView(miniMeterView) }
            miniMeterView = null
        }
    }

    private fun setCrosshairOverlay(show: Boolean) {
        crosshairVisible.value = show
        if (show && crosshairView == null) {
            val params = WindowManager.LayoutParams(
                110, 110,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT
            ).apply { gravity = Gravity.CENTER }

            val view = ComposeView(this).apply {
                setViewTreeLifecycleOwner(this@GameHudOverlayService)
                setViewTreeViewModelStoreOwner(this@GameHudOverlayService)
                setViewTreeSavedStateRegistryOwner(this@GameHudOverlayService)
                setContent {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val c = Offset(size.width / 2f, size.height / 2f)
                        val color = AetherColors.SignalOrange
                        drawLine(color, Offset(c.x - 20f, c.y), Offset(c.x - 6f, c.y), strokeWidth = 3.5f)
                        drawLine(color, Offset(c.x + 6f, c.y), Offset(c.x + 20f, c.y), strokeWidth = 3.5f)
                        drawLine(color, Offset(c.x, c.y - 20f), Offset(c.x, c.y - 6f), strokeWidth = 3.5f)
                        drawLine(color, Offset(c.x, c.y + 6f), Offset(c.x, c.y + 20f), strokeWidth = 3.5f)
                        drawCircle(color, radius = 3f, center = c)
                    }
                }
            }
            crosshairView = view
            windowManager.addView(view, params)
        } else if (!show && crosshairView != null) {
            runCatching { windowManager.removeView(crosshairView) }
            crosshairView = null
        }
    }

    @Composable
    private fun WhiteCubeControlPanel() {
        val telemetry by telemetryEngine.snapshot.collectAsState()
        val tier by PrivilegeManager.tier.collectAsState()
        val scope = rememberCoroutineScope()

        var expanded by remember { mutableStateOf(false) }
        var activeTab by remember { mutableStateOf(HudTab.HOME) }
        var hudMasterOn by remember { mutableStateOf(true) }
        var dndOn by remember { mutableStateOf(boosterEngine.isDndPermissionGranted()) }
        var bypassOn by remember { mutableStateOf(false) }
        var rotLocked by remember { mutableStateOf(false) }
        var perfMode by remember { mutableStateOf(PerformanceMode.BEAST) }
        var brightness by remember { mutableFloatStateOf(85f) }
        var statusMsg by remember { mutableStateOf<String?>(null) }

        Row(verticalAlignment = Alignment.CenterVertically) {
            // Minimalist Edge Handle blended directly with the game
            Box(
                modifier = Modifier
                    .padding(start = 2.dp)
                    .width(if (expanded) 10.dp else 14.dp)
                    .height(74.dp)
                    .clip(RoundedCornerShape(topEnd = 10.dp, bottomEnd = 10.dp))
                    .background(Color.White.copy(alpha = 0.88f))
                    .border(1.dp, AetherColors.BorderHairline, RoundedCornerShape(topEnd = 10.dp, bottomEnd = 10.dp))
                    .clickable { expanded = !expanded },
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .width(3.dp)
                        .height(28.dp)
                        .clip(CircleShape)
                        .background(AetherColors.PrecisionBlue)
                )
            }

            AnimatedVisibility(
                visible = expanded,
                enter = slideInHorizontally { -it },
                exit = slideOutHorizontally { -it }
            ) {
                val panelWidth = if (compactModeEnabled.value) 310.dp else 356.dp
                val panelHeight = if (compactModeEnabled.value) 316.dp else 354.dp

                Row(
                    modifier = Modifier
                        .padding(start = 8.dp)
                        .width(panelWidth)
                        .height(panelHeight)
                        .clip(RoundedCornerShape(22.dp))
                        .background(Color.White.copy(alpha = 0.97f))
                        .border(1.5.dp, AetherColors.BorderStrong, RoundedCornerShape(22.dp))
                ) {
                    // LEFT VERTICAL ICON RAIL (Matching Screenshot Structure)
                    Column(
                        modifier = Modifier
                            .width(56.dp)
                            .fillMaxHeight()
                            .background(AetherColors.SurfaceSoft)
                            .border(width = 1.dp, color = AetherColors.BorderHairline)
                            .padding(vertical = 12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.SpaceBetween
                    ) {
                        // Chamfered Blue Logo Badge
                        val badgeShape = GenericShape { size, _ ->
                            moveTo(size.width * 0.25f, 0f)
                            lineTo(size.width, 0f)
                            lineTo(size.width, size.height * 0.72f)
                            lineTo(size.width * 0.75f, size.height)
                            lineTo(0f, size.height)
                            lineTo(0f, size.height * 0.28f)
                            close()
                        }
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(badgeShape)
                                .background(AetherColors.PrecisionBlue),
                            contentAlignment = Alignment.Center
                        ) {
                            Text("Æ", color = Color.White, fontWeight = FontWeight.ExtraBold, fontSize = 14.sp)
                        }

                        // 5 Vertical Tab Icons
                        Column(
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            HudTab.entries.forEach { tab ->
                                val selected = activeTab == tab
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { activeTab = tab }
                                        .padding(horizontal = 6.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .width(3.dp)
                                            .height(18.dp)
                                            .clip(CircleShape)
                                            .background(if (selected) AetherColors.PrecisionBlue else Color.Transparent)
                                    )
                                    Spacer(Modifier.width(4.dp))
                                    Box(
                                        modifier = Modifier
                                            .size(36.dp)
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(if (selected) AetherColors.PrecisionBlue else Color.Transparent),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = tab.icon,
                                            contentDescription = tab.name,
                                            tint = if (selected) Color.White else AetherColors.InkSecondary,
                                            modifier = Modifier.size(19.dp)
                                        )
                                    }
                                }
                            }
                        }

                        Text(
                            text = "V1.0",
                            fontSize = 9.sp,
                            fontFamily = FontFamily.Monospace,
                            color = AetherColors.InkMuted
                        )
                    }

                    // RIGHT MAIN CONTENT AREA
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        // HEADER: AETHER PRO | CPU % | ■ LIVE
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text("AETHER", fontWeight = FontWeight.ExtraBold, fontSize = 13.sp, color = AetherColors.InkPrimary)
                                Text(
                                    text = "PRO",
                                    fontSize = 9.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = AetherColors.PrecisionBlue,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(4.dp))
                                        .background(AetherColors.PrecisionBlue.copy(alpha = 0.12f))
                                        .padding(horizontal = 5.dp, vertical = 2.dp)
                                )
                            }

                            Column(modifier = Modifier.width(58.dp)) {
                                Text(
                                    text = "CPU ${telemetry.cpuLoadPercent}%",
                                    fontSize = 9.sp,
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Bold,
                                    color = AetherColors.InkPrimary
                                )
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(3.dp)
                                        .clip(CircleShape)
                                        .background(AetherColors.BorderHairline)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth(telemetry.cpuLoadPercent / 100f)
                                            .fillMaxHeight()
                                            .background(AetherColors.PrecisionBlue)
                                    )
                                }
                            }

                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                modifier = Modifier.clickable { expanded = false }
                            ) {
                                Box(modifier = Modifier.size(6.dp).background(AetherColors.EmeraldNominal))
                                Text("LIVE", fontSize = 9.5.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, color = AetherColors.InkSecondary)
                            }
                        }

                        HorizontalDivider(color = AetherColors.BorderHairline)

                        // TAB CONTENT
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth()
                                .verticalScroll(rememberScrollState())
                        ) {
                            when (activeTab) {
                                HudTab.HOME -> HudHomeTab(
                                    telemetry = telemetry,
                                    statusMsg = statusMsg,
                                    onQuickBoost = {
                                        scope.launch {
                                            val trimmed = boosterEngine.trimBackgroundProcesses(activePackage.value)
                                            boosterEngine.applyPerformanceMode(PerformanceMode.BEAST, activePackage.value)
                                            statusMsg = "BOOSTED · TRIMMED $trimmed APPS"
                                        }
                                    }
                                )
                                HudTab.POWER -> HudPowerTab(
                                    mode = perfMode,
                                    bypassOn = bypassOn,
                                    brightness = brightness,
                                    onMode = { m ->
                                        perfMode = m
                                        scope.launch {
                                            statusMsg = boosterEngine.applyPerformanceMode(m, activePackage.value)
                                        }
                                    },
                                    onBypass = {
                                        scope.launch {
                                            val (ok, msg) = boosterEngine.setBypassCharging(!bypassOn)
                                            if (ok) bypassOn = !bypassOn
                                            statusMsg = msg
                                        }
                                    },
                                    onBrightness = {
                                        brightness = it
                                        boosterEngine.setBrightnessLock(true, it.toInt())
                                    }
                                )
                                HudTab.OVERLAY -> HudOverlayTab(
                                    hudMasterOn = hudMasterOn,
                                    fpsOn = fpsCounterVisible.value,
                                    pingOn = pingMeterVisible.value,
                                    compactOn = compactModeEnabled.value,
                                    onToggleMaster = {
                                        hudMasterOn = !hudMasterOn
                                        if (!hudMasterOn) {
                                            fpsCounterVisible.value = false
                                            pingMeterVisible.value = false
                                            syncMiniMeterOverlay()
                                        }
                                    },
                                    onToggleFps = {
                                        fpsCounterVisible.value = !fpsCounterVisible.value
                                        syncMiniMeterOverlay()
                                    },
                                    onTogglePing = {
                                        pingMeterVisible.value = !pingMeterVisible.value
                                        syncMiniMeterOverlay()
                                    },
                                    onToggleCompact = {
                                        compactModeEnabled.value = !compactModeEnabled.value
                                    }
                                )
                                HudTab.ANALYTICS -> HudAnalyticsTab(telemetry = telemetry)
                                HudTab.SETTINGS -> HudSettingsTab(
                                    dndOn = dndOn,
                                    crosshairOn = crosshairVisible.value,
                                    rotLocked = rotLocked,
                                    tierLabel = tier.name,
                                    onToggleDnd = {
                                        val next = !dndOn
                                        if (boosterEngine.setDndEnabled(next)) dndOn = next
                                        else statusMsg = "Grant DND in App"
                                    },
                                    onToggleCrosshair = { setCrosshairOverlay(!crosshairVisible.value) },
                                    onToggleRotation = {
                                        val next = !rotLocked
                                        if (boosterEngine.setRotationLock(next)) rotLocked = next
                                        else statusMsg = "Grant Write Settings in App"
                                    },
                                    onCloseHud = {
                                        removeOverlays()
                                        stopSelf()
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    @Composable
    private fun HudHomeTab(
        telemetry: TelemetrySnapshot,
        statusMsg: String?,
        onQuickBoost: () -> Unit
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AccentStatCard("AVG PING", if (telemetry.pingMs >= 0) "${telemetry.pingMs}ms" else "--ms", AetherColors.EmeraldNominal, Modifier.weight(1f))
                AccentStatCard("TEMP", "${"%.0f".format(telemetry.batteryTempC)}°C", AetherColors.EmeraldNominal, Modifier.weight(1f))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AccentStatCard("RAM USED", "${"%.1f".format(telemetry.usedRamGb)}GB", AetherColors.PrecisionBlue, Modifier.weight(1f))
                AccentStatCard("BATTERY", "${telemetry.batteryPercent}%", AetherColors.PrecisionBlue, Modifier.weight(1f))
            }

            // SYSTEM STATUS BAR CARD
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(AetherColors.SurfaceSoft)
                    .border(1.dp, AetherColors.BorderHairline, RoundedCornerShape(12.dp))
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("SYSTEM STATUS", fontSize = 9.5.sp, fontWeight = FontWeight.Bold, color = AetherColors.InkSecondary)
                    Text(telemetry.thermalStatusLabel, fontSize = 9.5.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, color = AetherColors.EmeraldNominal)
                }
                StatusProgressRow("CPU LOAD", telemetry.cpuLoadPercent)
                StatusProgressRow("MEMORY", telemetry.ramUsedPercent)
            }

            // CHAMFERED QUICK BOOST BUTTON (Matching Screenshot)
            val chamferShape = GenericShape { size, _ ->
                val cut = 14f
                moveTo(cut, 0f)
                lineTo(size.width, 0f)
                lineTo(size.width, size.height - cut)
                lineTo(size.width - cut, size.height)
                lineTo(0f, size.height)
                lineTo(0f, cut)
                close()
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(40.dp)
                    .clip(chamferShape)
                    .background(AetherColors.PrecisionBlue)
                    .clickable { onQuickBoost() },
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = statusMsg ?: "QUICK BOOST  ▶",
                    color = Color.White,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = 0.8.sp
                )
            }
        }
    }

    @Composable
    private fun HudPowerTab(
        mode: PerformanceMode,
        bypassOn: Boolean,
        brightness: Float,
        onMode: (PerformanceMode) -> Unit,
        onBypass: () -> Unit,
        onBrightness: (Float) -> Unit
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                PerformanceMode.entries.forEach { m ->
                    val active = m == mode
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (active) AetherColors.PrecisionBlue else AetherColors.SurfaceSoft)
                            .border(1.dp, if (active) AetherColors.PrecisionBlue else AetherColors.BorderHairline, RoundedCornerShape(10.dp))
                            .clickable { onMode(m) }
                            .padding(vertical = 8.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(m.shortTag, fontSize = 10.sp, fontWeight = FontWeight.Bold, color = if (active) Color.White else AetherColors.InkPrimary)
                    }
                }
            }
            OverlaySwitchRow("BYPASS CHARGING", "DIRECT MOTHERBOARD POWER", bypassOn, onBypass)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(AetherColors.SurfaceSoft)
                    .border(1.dp, AetherColors.BorderHairline, RoundedCornerShape(12.dp))
                    .padding(10.dp)
            ) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("LUX LOCK", fontSize = 10.sp, fontWeight = FontWeight.Bold)
                    Text("${brightness.toInt()}%", fontSize = 10.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, color = AetherColors.PrecisionBlue)
                }
                Slider(value = brightness, onValueChange = onBrightness, valueRange = 15f..100f)
            }
        }
    }

    @Composable
    private fun HudOverlayTab(
        hudMasterOn: Boolean,
        fpsOn: Boolean,
        pingOn: Boolean,
        compactOn: Boolean,
        onToggleMaster: () -> Unit,
        onToggleFps: () -> Unit,
        onTogglePing: () -> Unit,
        onToggleCompact: () -> Unit
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(AetherColors.SurfaceSoft)
                .border(1.dp, AetherColors.BorderHairline, RoundedCornerShape(14.dp))
                .padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("OVERLAY · LANDSCAPE", fontSize = 9.5.sp, fontFamily = FontFamily.Monospace, color = AetherColors.InkSecondary)
                Text("ARMED", fontSize = 9.5.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, color = AetherColors.EmeraldNominal)
            }
            HorizontalDivider(color = AetherColors.BorderHairline)
            OverlaySwitchRow("HUD ENABLED", "MASTER SWITCH", hudMasterOn, onToggleMaster)
            OverlaySwitchRow("FPS COUNTER", "IN-GAME ONLY", fpsOn, onToggleFps)
            OverlaySwitchRow("PING METER", "TCP · 3S TICK", pingOn, onTogglePing)
            OverlaySwitchRow("COMPACT MODE", "SMALL FOOTPRINT", compactOn, onToggleCompact)
        }
    }

    @Composable
    private fun HudAnalyticsTab(telemetry: TelemetrySnapshot) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AccentStatCard("FPS", telemetry.fps?.toString() ?: "SHIZUKU", AetherColors.PrecisionBlue, Modifier.weight(1f))
                AccentStatCard("CPU", "${telemetry.cpuFreqMhz} MHz", AetherColors.SignalOrange, Modifier.weight(1f))
            }
            LiveOscilloscopeGraph(
                samples = telemetry.fpsHistory,
                lineColor = AetherColors.PrecisionBlue,
                modifier = Modifier.fillMaxWidth().height(95.dp)
            )
            Text(
                text = "Power Draw: ${"%.1f".format(telemetry.batteryWattage)} W · ${if (telemetry.isCharging) "CHARGING" else "BATTERY"}",
                fontSize = 10.sp,
                fontFamily = FontFamily.Monospace,
                color = AetherColors.InkSecondary
            )
        }
    }

    @Composable
    private fun HudSettingsTab(
        dndOn: Boolean,
        crosshairOn: Boolean,
        rotLocked: Boolean,
        tierLabel: String,
        onToggleDnd: () -> Unit,
        onToggleCrosshair: () -> Unit,
        onToggleRotation: () -> Unit,
        onCloseHud: () -> Unit
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OverlaySwitchRow("DND CALL BLOCK", "MUTE ALERTS", dndOn, onToggleDnd)
            OverlaySwitchRow("CROSSHAIR PRO", "CENTER RETICLE", crosshairOn, onToggleCrosshair)
            OverlaySwitchRow("ROTATION LOCK", "LOCK LANDSCAPE", rotLocked, onToggleRotation)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(AetherColors.SurfaceSoft)
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("PRIVILEGE: $tierLabel", fontSize = 10.sp, fontFamily = FontFamily.Monospace, color = AetherColors.InkSecondary)
                Text("CLOSE HUD", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = AetherColors.CrimsonAlert, modifier = Modifier.clickable { onCloseHud() })
            }
        }
    }

    @Composable
    private fun AccentStatCard(label: String, value: String, accent: Color, modifier: Modifier) {
        Row(
            modifier = modifier
                .clip(RoundedCornerShape(12.dp))
                .background(AetherColors.SurfaceSoft)
                .border(1.dp, AetherColors.BorderHairline, RoundedCornerShape(12.dp))
                .height(54.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .width(4.dp)
                    .fillMaxHeight()
                    .background(accent)
            )
            Column(modifier = Modifier.padding(horizontal = 10.dp)) {
                Text(label, fontSize = 9.sp, fontWeight = FontWeight.Bold, color = AetherColors.InkMuted)
                Text(value, fontSize = 15.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.ExtraBold, color = accent)
            }
        }
    }

    @Composable
    private fun StatusProgressRow(label: String, percent: Int) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(label, fontSize = 9.5.sp, fontFamily = FontFamily.Monospace, color = AetherColors.InkSecondary, modifier = Modifier.width(64.dp))
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(5.dp)
                    .clip(CircleShape)
                    .background(AetherColors.BorderHairline)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth((percent / 100f).coerceIn(0.05f, 1f))
                        .fillMaxHeight()
                        .background(AetherColors.PrecisionBlue)
                )
            }
            Text("$percent%", fontSize = 9.5.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, color = AetherColors.InkPrimary)
        }
    }

    @Composable
    private fun OverlaySwitchRow(title: String, subtitle: String, checked: Boolean, onToggle: () -> Unit) {
        val thumbOffset by animateDpAsState(
            targetValue = if (checked) 18.dp else 3.dp,
            animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
            label = "hudThumb"
        )
        val trackBg by animateColorAsState(
            targetValue = if (checked) AetherColors.PrecisionBlue.copy(alpha = 0.16f) else Color(0xFFE2E8F0),
            label = "hudTrack"
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(Color.White)
                .border(1.dp, AetherColors.BorderHairline, RoundedCornerShape(10.dp))
                .clickable { onToggle() }
                .padding(horizontal = 10.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text(title, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold, color = AetherColors.InkPrimary)
                Text(subtitle, fontSize = 9.sp, fontFamily = FontFamily.Monospace, color = AetherColors.InkMuted)
            }
            Box(
                modifier = Modifier
                    .width(38.dp)
                    .height(22.dp)
                    .clip(RoundedCornerShape(7.dp))
                    .background(trackBg)
                    .border(1.dp, if (checked) AetherColors.PrecisionBlue else AetherColors.BorderStrong, RoundedCornerShape(7.dp)),
                contentAlignment = Alignment.CenterStart
            ) {
                Box(
                    modifier = Modifier
                        .offset(x = thumbOffset)
                        .size(16.dp)
                        .clip(RoundedCornerShape(5.dp))
                        .background(if (checked) AetherColors.PrecisionBlue else AetherColors.InkMuted)
                )
            }
        }
    }

    private fun removeOverlays() {
        hudComposeView?.let { runCatching { windowManager.removeView(it) } }
        hudComposeView = null
        crosshairView?.let { runCatching { windowManager.removeView(it) } }
        crosshairView = null
        miniMeterView?.let { runCatching { windowManager.removeView(it) } }
        miniMeterView = null
    }

    private fun buildNotification(): Notification {
        return NotificationCompat.Builder(this, AetherApplication.HUD_CHANNEL_ID)
            .setContentTitle("Aether Pro HUD")
            .setContentText("Active for ${activeGameName.value}")
            .setSmallIcon(android.R.drawable.ic_menu_manage)
            .setOngoing(true)
            .build()
    }

    override fun onDestroy() {
        telemetryEngine.stopPolling()
        removeOverlays()
        store.clear()
        super.onDestroy()
    }
}
