package com.aether.gamespace.ui.screens

import android.graphics.Bitmap
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.drawable.toBitmap
import com.aether.gamespace.core.PerformanceMode
import com.aether.gamespace.core.PrivilegeManager
import com.aether.gamespace.core.PrivilegeTier
import com.aether.gamespace.data.InstalledGame
import com.aether.gamespace.recorder.ScreenRecordService
import com.aether.gamespace.ui.MainViewModel
import com.aether.gamespace.ui.components.LiveOscilloscopeGraph
import com.aether.gamespace.ui.components.TactileSwitchTile
import com.aether.gamespace.ui.components.orbitingPerimeterDot
import com.aether.gamespace.ui.theme.AetherColors

enum class ConsoleTab(val title: String) {
    LIBRARY("LIBRARY"),
    PERFORMANCE("PERFORMANCE"),
    PLUGINS("PLUGINS & SYSTEM")
}

@Composable
fun AetherConsoleApp(
    viewModel: MainViewModel,
    hasOverlayPerm: Boolean,
    hasDndPerm: Boolean,
    hasWriteSettingsPerm: Boolean,
    onRequestOverlay: () -> Unit,
    onRequestDnd: () -> Unit,
    onRequestWriteSettings: () -> Unit,
    onToggleScreenRecord: () -> Unit
) {
    val telemetry by viewModel.telemetry.collectAsState()
    val privilegeTier by viewModel.privilegeTier.collectAsState()
    val games by viewModel.games.collectAsState()
    val selectedGame by viewModel.selectedGame.collectAsState()
    val profile by viewModel.activeProfile.collectAsState()
    val globalMode by viewModel.globalMode.collectAsState()
    val toastMsg by viewModel.toastMessage.collectAsState()

    var currentTab by remember { mutableStateOf(ConsoleTab.LIBRARY) }
    var showAddAppDialog by remember { mutableStateOf(false) }

    val ambientTint by animateColorAsState(
        targetValue = when (globalMode) {
            PerformanceMode.ECO -> AetherColors.EmeraldNominal.copy(alpha = 0.08f)
            PerformanceMode.BALANCED -> AetherColors.PrecisionBlue.copy(alpha = 0.08f)
            PerformanceMode.BEAST -> AetherColors.SignalOrange.copy(alpha = 0.10f)
        },
        label = "ambient"
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.radialGradient(
                    colors = listOf(ambientTint, AetherColors.CanvasWhite)
                )
            )
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // TOP LANDSCAPE BAR
            TopConsoleBar(
                mode = globalMode,
                tempC = telemetry.batteryTempC,
                pingMs = telemetry.pingMs,
                batteryPct = telemetry.batteryPercent,
                tier = privilegeTier,
                onModeSelected = { viewModel.setGlobalMode(it) },
                onAddAppClick = {
                    viewModel.loadAllAppsForPicker()
                    showAddAppDialog = true
                }
            )

            // MAIN WORKSPACE
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 12.dp)
            ) {
                when (currentTab) {
                    ConsoleTab.LIBRARY -> LibraryStage(
                        games = games,
                        selectedGame = selectedGame,
                        profile = profile,
                        telemetry = telemetry,
                        onSelectGame = { viewModel.selectGame(it) },
                        onUpdateProfile = { viewModel.updateProfile(it) },
                        onLaunch = { viewModel.launchSelectedGame(hasOverlayPerm) },
                        onAddApp = {
                            viewModel.loadAllAppsForPicker()
                            showAddAppDialog = true
                        }
                    )
                    ConsoleTab.PERFORMANCE -> PerformanceStage(
                        telemetry = telemetry,
                        tier = privilegeTier,
                        bypassOn = profile.bypassCharging,
                        onToggleBypass = { viewModel.toggleBypassCharging(it) },
                        onTrimRam = { viewModel.trimRam() },
                        onConnectShizuku = {
                            if (!PrivilegeManager.requestShizukuPermission()) {
                                viewModel.showToast("Install/Start Shizuku app or grant Root")
                            }
                        }
                    )
                    ConsoleTab.PLUGINS -> PluginsSystemStage(
                        hasOverlayPerm = hasOverlayPerm,
                        hasDndPerm = hasDndPerm,
                        hasWriteSettingsPerm = hasWriteSettingsPerm,
                        onRequestOverlay = onRequestOverlay,
                        onRequestDnd = onRequestDnd,
                        onRequestWriteSettings = onRequestWriteSettings,
                        onToggleRecord = onToggleScreenRecord
                    )
                }
            }
        }

        // BOTTOM FLOATING CONSOLE DOCK
        Row(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 12.dp)
                .clip(CircleShape)
                .background(Color.White.copy(alpha = 0.94f))
                .border(1.dp, AetherColors.BorderStrong, CircleShape)
                .padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            ConsoleTab.entries.forEach { tab ->
                val active = currentTab == tab
                Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(if (active) AetherColors.InkPrimary else Color.Transparent)
                        .clickable { currentTab = tab }
                        .padding(horizontal = 18.dp, vertical = 7.dp)
                ) {
                    Text(
                        text = tab.title,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (active) Color.White else AetherColors.InkSecondary
                    )
                }
            }
        }

        // TOAST BANNER
        if (toastMsg != null) {
            LaunchedEffect(toastMsg) {
                kotlinx.coroutines.delay(2000)
                viewModel.clearToast()
            }
            Box(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 60.dp)
                    .clip(CircleShape)
                    .background(AetherColors.InkPrimary)
                    .padding(horizontal = 16.dp, vertical = 7.dp)
            ) {
                Text(toastMsg!!, color = Color.White, fontSize = 11.sp, fontFamily = FontFamily.Monospace)
            }
        }

        // ADD APP TO GAME SPACE DIALOG
        if (showAddAppDialog) {
            AddGameDialog(
                apps = viewModel.allApps.collectAsState().value,
                onDismiss = { showAddAppDialog = false },
                onPick = { pkg ->
                    viewModel.addCustomApp(pkg)
                    showAddAppDialog = false
                }
            )
        }
    }
}

@Composable
private fun TopConsoleBar(
    mode: PerformanceMode,
    tempC: Float,
    pingMs: Int,
    batteryPct: Int,
    tier: PrivilegeTier,
    onModeSelected: (PerformanceMode) -> Unit,
    onAddAppClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(54.dp)
            .background(Color.White.copy(alpha = 0.85f))
            .border(width = 1.dp, color = AetherColors.BorderHairline)
            .padding(horizontal = 20.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(
                modifier = Modifier
                    .size(30.dp)
                    .clip(RoundedCornerShape(9.dp))
                    .background(AetherColors.InkPrimary),
                contentAlignment = Alignment.Center
            ) {
                Text("Æ", color = Color.White, fontWeight = FontWeight.ExtraBold, fontSize = 14.sp)
            }
            Text("AETHER SPACE", fontWeight = FontWeight.ExtraBold, fontSize = 14.sp, letterSpacing = 0.8.sp)
            Text(
                text = tier.name,
                fontSize = 10.sp,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                color = if (tier == PrivilegeTier.STANDARD) AetherColors.InkMuted else AetherColors.EmeraldNominal,
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(AetherColors.SurfaceSoft)
                    .padding(horizontal = 6.dp, vertical = 2.dp)
            )
        }

        // Performance Mode Segmented Switcher
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(12.dp))
                .background(AetherColors.SurfaceSoft)
                .border(1.dp, AetherColors.BorderHairline, RoundedCornerShape(12.dp))
                .padding(3.dp),
            horizontalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            PerformanceMode.entries.forEach { m ->
                val active = m == mode
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(9.dp))
                        .background(if (active) Color.White else Color.Transparent)
                        .clickable { onModeSelected(m) }
                        .padding(horizontal = 12.dp, vertical = 5.dp)
                ) {
                    Text(
                        text = m.shortTag,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = when {
                            active && m == PerformanceMode.BEAST -> AetherColors.SignalOrange
                            active && m == PerformanceMode.ECO -> AetherColors.EmeraldNominal
                            active -> AetherColors.InkPrimary
                            else -> AetherColors.InkSecondary
                        }
                    )
                }
            }
        }

        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(Color.White)
                    .border(1.dp, AetherColors.BorderHairline, CircleShape)
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("${"%.1f".format(tempC)}°C", fontSize = 11.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold)
                Text(if (pingMs >= 0) "${pingMs}ms" else "--ms", fontSize = 11.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold)
                Text("$batteryPct%", fontSize = 11.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold)
            }

            IconButton(
                onClick = onAddAppClick,
                modifier = Modifier
                    .size(32.dp)
                    .clip(CircleShape)
                    .background(AetherColors.InkPrimary)
            ) {
                Icon(Icons.Rounded.Add, contentDescription = "Add Game", tint = Color.White, modifier = Modifier.size(18.dp))
            }
        }
    }
}

@Composable
private fun LibraryStage(
    games: List<InstalledGame>,
    selectedGame: InstalledGame?,
    profile: com.aether.gamespace.data.GameProfile,
    telemetry: com.aether.gamespace.core.TelemetrySnapshot,
    onSelectGame: (InstalledGame) -> Unit,
    onUpdateProfile: (com.aether.gamespace.data.GameProfile) -> Unit,
    onLaunch: () -> Unit,
    onAddApp: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxSize().padding(bottom = 44.dp),
        horizontalArrangement = Arrangement.spacedBy(18.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (games.isEmpty()) {
            Box(
                modifier = Modifier
                    .weight(1.5f)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(22.dp))
                    .background(Color.White)
                    .border(1.dp, AetherColors.BorderHairline, RoundedCornerShape(22.dp)),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("No Play Store Games Auto-Detected", fontWeight = FontWeight.Bold, fontSize = 15.sp)
                    Button(onClick = onAddApp) {
                        Text("Add Any Installed Game")
                    }
                }
            }
        } else {
            LazyRow(
                modifier = Modifier.weight(1.55f).fillMaxHeight(),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                items(games, key = { it.packageName }) { game ->
                    val isSelected = selectedGame?.packageName == game.packageName
                    GamePosterCard(
                        game = game,
                        selected = isSelected,
                        onClick = { onSelectGame(game) }
                    )
                }
            }
        }

        // Right-side Inspector Panel
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
                .clip(RoundedCornerShape(22.dp))
                .background(Color.White.copy(alpha = 0.92f))
                .border(1.5.dp, AetherColors.BorderHairline, RoundedCornerShape(22.dp))
                .padding(14.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Column {
                Text(
                    text = selectedGame?.name ?: "SELECT A GAME",
                    fontSize = 17.sp,
                    fontWeight = FontWeight.ExtraBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = selectedGame?.packageName ?: "No package selected",
                    fontSize = 10.sp,
                    fontFamily = FontFamily.Monospace,
                    color = AetherColors.InkMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StatCell("FPS", telemetry.fps?.toString() ?: "READY", Modifier.weight(1f))
                StatCell("FREE RAM", "${"%.1f".format(telemetry.freeRamGb)}G", Modifier.weight(1f))
                StatCell("THERMAL", telemetry.thermalStatusLabel, Modifier.weight(1f))
            }

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TactileSwitchTile(
                        label = "DND Block",
                        checked = profile.dndEnabled,
                        onToggle = { onUpdateProfile(profile.copy(dndEnabled = !profile.dndEnabled)) },
                        modifier = Modifier.weight(1f)
                    )
                    TactileSwitchTile(
                        label = "Lux Lock",
                        checked = profile.brightnessLock,
                        onToggle = { onUpdateProfile(profile.copy(brightnessLock = !profile.brightnessLock)) },
                        modifier = Modifier.weight(1f)
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TactileSwitchTile(
                        label = "Crosshair",
                        checked = profile.crosshairEnabled,
                        onToggle = { onUpdateProfile(profile.copy(crosshairEnabled = !profile.crosshairEnabled)) },
                        modifier = Modifier.weight(1f)
                    )
                    TactileSwitchTile(
                        label = "Bypass Chg",
                        checked = profile.bypassCharging,
                        onToggle = { onUpdateProfile(profile.copy(bypassCharging = !profile.bypassCharging)) },
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            Button(
                onClick = onLaunch,
                enabled = selectedGame != null,
                colors = ButtonDefaults.buttonColors(containerColor = AetherColors.SignalOrange),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth().height(46.dp)
            ) {
                Icon(Icons.Rounded.PlayArrow, contentDescription = null)
                Spacer(Modifier.width(6.dp))
                Text("LAUNCH & WHITE CUBE", fontWeight = FontWeight.ExtraBold, fontSize = 12.5.sp)
            }
        }
    }
}

@Composable
private fun GamePosterCard(
    game: InstalledGame,
    selected: Boolean,
    onClick: () -> Unit
) {
    val iconBitmap: Bitmap? = remember(game.packageName) {
        game.icon?.let { runCatching { it.toBitmap(128, 128) }.getOrNull() }
    }

    Column(
        modifier = Modifier
            .width(if (selected) 216.dp else 190.dp)
            .fillMaxHeight(if (selected) 0.96f else 0.88f)
            .orbitingPerimeterDot(active = selected, cornerRadius = 22.dp)
            .clip(RoundedCornerShape(22.dp))
            .background(Color.White)
            .border(
                width = if (selected) 2.dp else 1.dp,
                color = if (selected) AetherColors.SignalOrange.copy(alpha = 0.6f) else AetherColors.BorderHairline,
                shape = RoundedCornerShape(22.dp)
            )
            .clickable { onClick() }
            .padding(7.dp)
    ) {
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(
                    Brush.linearGradient(
                        colors = if (selected) {
                            listOf(Color(0xFF1F2937), Color(0xFF0F172A))
                        } else {
                            listOf(Color(0xFF334155), Color(0xFF1E293B))
                        }
                    )
                )
                .padding(12.dp)
        ) {
            if (iconBitmap != null) {
                Image(
                    bitmap = iconBitmap.asImageBitmap(),
                    contentDescription = game.name,
                    modifier = Modifier
                        .size(64.dp)
                        .align(Alignment.Center)
                        .clip(RoundedCornerShape(16.dp))
                )
            }
            Text(
                text = game.name,
                color = Color.White,
                fontWeight = FontWeight.ExtraBold,
                fontSize = 15.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.align(Alignment.BottomStart)
            )
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 6.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text("PROFILE READY", fontSize = 9.5.sp, fontFamily = FontFamily.Monospace, color = AetherColors.InkMuted)
            Text(if (selected) "ACTIVE" else "TAP", fontSize = 9.5.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, color = if (selected) AetherColors.SignalOrange else AetherColors.InkMuted)
        }
    }
}

@Composable
private fun PerformanceStage(
    telemetry: com.aether.gamespace.core.TelemetrySnapshot,
    tier: PrivilegeTier,
    bypassOn: Boolean,
    onToggleBypass: (Boolean) -> Unit,
    onTrimRam: () -> Unit,
    onConnectShizuku: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxSize().padding(bottom = 44.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
                .clip(RoundedCornerShape(20.dp))
                .background(Color.White)
                .border(1.dp, AetherColors.BorderHairline, RoundedCornerShape(20.dp))
                .padding(16.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Text("HARDWARE TELEMETRY & PRIVILEGE", fontWeight = FontWeight.ExtraBold, fontSize = 13.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StatCell("CPU CLOCK", "${telemetry.cpuFreqMhz} MHz", Modifier.weight(1f))
                StatCell("POWER", "${"%.1f".format(telemetry.batteryWattage)} W", Modifier.weight(1f))
                StatCell("FREE RAM", "${"%.1f".format(telemetry.freeRamGb)} GB", Modifier.weight(1f))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = onTrimRam,
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.buttonColors(containerColor = AetherColors.InkPrimary)
                ) { Text("TRIM BACKGROUND RAM", fontSize = 11.sp) }

                OutlinedButton(
                    onClick = onConnectShizuku,
                    modifier = Modifier.weight(1f)
                ) { Text(if (tier == PrivilegeTier.STANDARD) "LINK SHIZUKU" else "TIER: ${tier.name}", fontSize = 11.sp) }
            }
            TactileSwitchTile(
                label = "Bypass Charging (Charge Separation)",
                checked = bypassOn,
                onToggle = { onToggleBypass(!bypassOn) },
                modifier = Modifier.fillMaxWidth()
            )
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
                .clip(RoundedCornerShape(20.dp))
                .background(Color.White)
                .border(1.dp, AetherColors.BorderHairline, RoundedCornerShape(20.dp))
                .padding(16.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("REAL-TIME FPS OSCILLOSCOPE", fontWeight = FontWeight.ExtraBold, fontSize = 13.sp)
                Text(
                    text = telemetry.fps?.let { "$it FPS" } ?: "NEEDS SHIZUKU/ROOT",
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = AetherColors.PrecisionBlue
                )
            }
            LiveOscilloscopeGraph(
                samples = telemetry.fpsHistory,
                modifier = Modifier.fillMaxWidth().weight(1f).padding(vertical = 10.dp)
            )
            Text(
                text = "SurfaceFlinger compositor metrics active when Root or Shizuku is granted.",
                fontSize = 11.sp,
                color = AetherColors.InkSecondary
            )
        }
    }
}

@Composable
private fun PluginsSystemStage(
    hasOverlayPerm: Boolean,
    hasDndPerm: Boolean,
    hasWriteSettingsPerm: Boolean,
    onRequestOverlay: () -> Unit,
    onRequestDnd: () -> Unit,
    onRequestWriteSettings: () -> Unit,
    onToggleRecord: () -> Unit
) {
    val isRecording by ScreenRecordService.isRecording.collectAsState()

    Row(
        modifier = Modifier.fillMaxSize().padding(bottom = 44.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
                .clip(RoundedCornerShape(20.dp))
                .background(Color.White)
                .border(1.dp, AetherColors.BorderHairline, RoundedCornerShape(20.dp))
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text("SYSTEM PERMISSION READINESS", fontWeight = FontWeight.ExtraBold, fontSize = 13.sp)
            PermissionRow("Display Over Apps (White Cube HUD)", hasOverlayPerm, onRequestOverlay)
            PermissionRow("Do Not Disturb (Call & Alert Block)", hasDndPerm, onRequestDnd)
            PermissionRow("Write System Settings (Lux Lock)", hasWriteSettingsPerm, onRequestWriteSettings)
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
                .clip(RoundedCornerShape(20.dp))
                .background(Color.White)
                .border(1.dp, AetherColors.BorderHairline, RoundedCornerShape(20.dp))
                .padding(16.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Text("GAMEPLAY PLUGINS", fontWeight = FontWeight.ExtraBold, fontSize = 13.sp)
            Text(
                "Record gameplay in 60 FPS MP4 directly to Movies/AetherGameSpace via Android MediaProjection.",
                fontSize = 12.sp,
                color = AetherColors.InkSecondary
            )
            Button(
                onClick = onToggleRecord,
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (isRecording) AetherColors.CrimsonAlert else AetherColors.InkPrimary
                ),
                modifier = Modifier.fillMaxWidth().height(48.dp)
            ) {
                Text(if (isRecording) "STOP SCREEN RECORDING" else "START 60 FPS SCREEN RECORDER", fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun PermissionRow(title: String, granted: Boolean, onGrant: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(AetherColors.SurfaceSoft)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(title, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
        TextButton(onClick = onGrant, enabled = !granted) {
            Text(
                text = if (granted) "GRANTED" else "GRANT",
                fontWeight = FontWeight.Bold,
                color = if (granted) AetherColors.EmeraldNominal else AetherColors.SignalOrange
            )
        }
    }
}

@Composable
private fun StatCell(label: String, value: String, modifier: Modifier) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(AetherColors.SurfaceSoft)
            .border(1.dp, AetherColors.BorderHairline, RoundedCornerShape(12.dp))
            .padding(8.dp)
    ) {
        Text(label, fontSize = 9.5.sp, fontWeight = FontWeight.Bold, color = AetherColors.InkMuted)
        Text(value, fontSize = 13.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}

@Composable
private fun AddGameDialog(
    apps: List<InstalledGame>,
    onDismiss: () -> Unit,
    onPick: (String) -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add App to Aether Space", fontWeight = FontWeight.Bold) },
        text = {
            LazyColumn(modifier = Modifier.height(220.dp)) {
                items(apps, key = { it.packageName }) { app ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onPick(app.packageName) }
                            .padding(vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(app.name, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("CLOSE") }
        }
    )
}
