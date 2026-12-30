package com.aether.gamespace

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import com.aether.gamespace.core.PrivilegeManager
import com.topjohnwu.superuser.Shell

class AetherApplication : Application() {

    companion object {
        const val HUD_CHANNEL_ID = "aether_hud_channel"
        const val REC_CHANNEL_ID = "aether_rec_channel"

        init {
            Shell.enableVerboseLogging = BuildConfig.DEBUG
            Shell.setDefaultBuilder(
                Shell.Builder.create()
                    .setFlags(Shell.FLAG_MOUNT_MASTER)
                    .setTimeout(5)
            )
        }
    }

    override fun onCreate() {
        super.onCreate()
        createNotificationChannels()
        PrivilegeManager.init(this)
    }

    private fun createNotificationChannels() {
        val manager = getSystemService(NotificationManager::class.java)
        val hudChannel = NotificationChannel(
            HUD_CHANNEL_ID,
            "White Cube In-Game HUD",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Keeps the lightweight in-game overlay active"
            setShowBadge(false)
        }

        val recChannel = NotificationChannel(
            REC_CHANNEL_ID,
            "Gameplay Screen Recorder",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Active while recording gameplay"
        }

        manager.createNotificationChannel(hudChannel)
        manager.createNotificationChannel(recChannel)
    }
}
