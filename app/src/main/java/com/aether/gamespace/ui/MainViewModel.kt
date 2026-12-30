package com.aether.gamespace.ui

import android.app.Application
import android.content.Intent
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.aether.gamespace.core.HardwareTelemetryEngine
import com.aether.gamespace.core.PerformanceMode
import com.aether.gamespace.core.PrivilegeManager
import com.aether.gamespace.core.PrivilegeTier
import com.aether.gamespace.core.SystemBoosterEngine
import com.aether.gamespace.core.TelemetrySnapshot
import com.aether.gamespace.data.GameProfile
import com.aether.gamespace.data.GameRepository
import com.aether.gamespace.data.InstalledGame
import com.aether.gamespace.overlay.GameHudOverlayService
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val repo = GameRepository(application)
    private val telemetryEngine = HardwareTelemetryEngine(application)
    val boosterEngine = SystemBoosterEngine(application)

    val telemetry: StateFlow<TelemetrySnapshot> = telemetryEngine.snapshot
    val privilegeTier: StateFlow<PrivilegeTier> = PrivilegeManager.tier

    private val _games = MutableStateFlow<List<InstalledGame>>(emptyList())
    val games: StateFlow<List<InstalledGame>> = _games.asStateFlow()

    private val _allApps = MutableStateFlow<List<InstalledGame>>(emptyList())
    val allApps: StateFlow<List<InstalledGame>> = _allApps.asStateFlow()

    private val _selectedGame = MutableStateFlow<InstalledGame?>(null)
    val selectedGame: StateFlow<InstalledGame?> = _selectedGame.asStateFlow()

    private val _activeProfile = MutableStateFlow(GameProfile(""))
    val activeProfile: StateFlow<GameProfile> = _activeProfile.asStateFlow()

    private val _globalMode = MutableStateFlow(PerformanceMode.BEAST)
    val globalMode: StateFlow<PerformanceMode> = _globalMode.asStateFlow()

    private val _toastMessage = MutableStateFlow<String?>(null)
    val toastMessage: StateFlow<String?> = _toastMessage.asStateFlow()

    init {
        telemetryEngine.startPolling(1000L)
        refreshGames()
    }

    fun refreshGames() {
        viewModelScope.launch {
            val found = repo.scanInstalledGames()
            _games.value = found
            if (_selectedGame.value == null && found.isNotEmpty()) {
                selectGame(found.first())
            }
        }
    }

    fun loadAllAppsForPicker() {
        viewModelScope.launch {
            _allApps.value = repo.scanAllLaunchableApps()
        }
    }

    fun addCustomApp(pkg: String) {
        viewModelScope.launch {
            repo.addCustomGame(pkg)
            refreshGames()
            showToast("Added to Game Space")
        }
    }

    fun selectGame(game: InstalledGame) {
        _selectedGame.value = game
        viewModelScope.launch {
            repo.observeProfile(game.packageName).collectLatest { profile ->
                if (_selectedGame.value?.packageName == game.packageName) {
                    _activeProfile.value = profile
                    _globalMode.value = profile.mode
                }
            }
        }
    }

    fun setGlobalMode(mode: PerformanceMode) {
        _globalMode.value = mode
        val game = _selectedGame.value
        if (game != null) {
            updateProfile(_activeProfile.value.copy(mode = mode))
        }
        viewModelScope.launch {
            val msg = boosterEngine.applyPerformanceMode(mode, game?.packageName)
            showToast(msg)
        }
    }

    fun updateProfile(profile: GameProfile) {
        _activeProfile.value = profile
        viewModelScope.launch {
            repo.saveProfile(profile)
        }
    }

    fun trimRam() {
        viewModelScope.launch {
            val count = boosterEngine.trimBackgroundProcesses(_selectedGame.value?.packageName)
            showToast("Boosted: trimmed $count background apps")
        }
    }

    fun toggleBypassCharging(enable: Boolean) {
        viewModelScope.launch {
            val (ok, msg) = boosterEngine.setBypassCharging(enable)
            if (ok) {
                updateProfile(_activeProfile.value.copy(bypassCharging = enable))
            }
            showToast(msg)
        }
    }

    fun launchSelectedGame(hasOverlayPermission: Boolean) {
        val game = _selectedGame.value ?: return
        val profile = _activeProfile.value
        val ctx = getApplication<Application>()

        viewModelScope.launch {
            boosterEngine.applyPerformanceMode(profile.mode, game.packageName)
            if (profile.dndEnabled) boosterEngine.setDndEnabled(true)
            if (profile.brightnessLock) boosterEngine.setBrightnessLock(true, profile.brightnessPercent)
            boosterEngine.trimBackgroundProcesses(game.packageName)

            if (hasOverlayPermission) {
                val hudIntent = Intent(ctx, GameHudOverlayService::class.java).apply {
                    action = GameHudOverlayService.ACTION_SHOW
                    putExtra(GameHudOverlayService.EXTRA_GAME_NAME, game.name)
                    putExtra(GameHudOverlayService.EXTRA_PACKAGE, game.packageName)
                }
                ctx.startForegroundService(hudIntent)
            }

            game.launchIntent?.let { launch ->
                launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                ctx.startActivity(launch)
            } ?: showToast("Cannot launch ${game.name}")
        }
    }

    fun showToast(msg: String) {
        _toastMessage.value = msg
    }

    fun clearToast() {
        _toastMessage.value = null
    }

    override fun onCleared() {
        telemetryEngine.stopPolling()
        super.onCleared()
    }
}
