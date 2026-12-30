package com.aether.gamespace

import android.app.Activity
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.mutableStateOf
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.aether.gamespace.core.PrivilegeManager
import com.aether.gamespace.recorder.ScreenRecordService
import com.aether.gamespace.ui.MainViewModel
import com.aether.gamespace.ui.screens.AetherConsoleApp
import com.aether.gamespace.ui.theme.AetherTheme

class MainActivity : ComponentActivity() {

    private val viewModel: MainViewModel by viewModels()

    private val overlayGranted = mutableStateOf(false)
    private val dndGranted = mutableStateOf(false)
    private val writeSettingsGranted = mutableStateOf(false)

    private val screenRecordLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK && result.data != null) {
            val svc = Intent(this, ScreenRecordService::class.java).apply {
                action = ScreenRecordService.ACTION_START
                putExtra(ScreenRecordService.EXTRA_RESULT_CODE, result.resultCode)
                putExtra(ScreenRecordService.EXTRA_DATA, result.data)
            }
            startForegroundService(svc)
            viewModel.showToast("Screen recording started (60 FPS)")
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableImmersiveLandscape()
        refreshPermissions()

        setContent {
            AetherTheme {
                AetherConsoleApp(
                    viewModel = viewModel,
                    hasOverlayPerm = overlayGranted.value,
                    hasDndPerm = dndGranted.value,
                    hasWriteSettingsPerm = writeSettingsGranted.value,
                    onRequestOverlay = {
                        val intent = Intent(
                            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                            Uri.parse("package:$packageName")
                        )
                        startActivity(intent)
                    },
                    onRequestDnd = {
                        startActivity(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))
                    },
                    onRequestWriteSettings = {
                        val intent = Intent(
                            Settings.ACTION_MANAGE_WRITE_SETTINGS,
                            Uri.parse("package:$packageName")
                        )
                        startActivity(intent)
                    },
                    onToggleScreenRecord = {
                        if (ScreenRecordService.isRecording.value) {
                            startService(Intent(this, ScreenRecordService::class.java).apply {
                                action = ScreenRecordService.ACTION_STOP
                            })
                            viewModel.showToast("Recording saved to Movies/AetherGameSpace")
                        } else {
                            val mpm = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
                            screenRecordLauncher.launch(mpm.createScreenCaptureIntent())
                        }
                    }
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        refreshPermissions()
        PrivilegeManager.refreshPrivilegeTier()
    }

    private fun refreshPermissions() {
        overlayGranted.value = Settings.canDrawOverlays(this)
        dndGranted.value = viewModel.boosterEngine.isDndPermissionGranted()
        writeSettingsGranted.value = Settings.System.canWrite(this)
    }

    private fun enableImmersiveLandscape() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    }
}
