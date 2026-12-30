package com.aether.gamespace.core

import android.content.Context
import android.content.pm.PackageManager
import com.topjohnwu.superuser.Shell
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import rikka.shizuku.Shizuku
import java.io.BufferedReader
import java.io.InputStreamReader

enum class PrivilegeTier {
    ROOT,
    SHIZUKU,
    STANDARD
}

object PrivilegeManager {

    private const val SHIZUKU_REQ_CODE = 1001

    private val _tier = MutableStateFlow(PrivilegeTier.STANDARD)
    val tier: StateFlow<PrivilegeTier> = _tier.asStateFlow()

    private val _shizukuBinderAlive = MutableStateFlow(false)
    val shizukuBinderAlive: StateFlow<Boolean> = _shizukuBinderAlive.asStateFlow()

    private val binderListener = Shizuku.OnBinderReceivedListener {
        _shizukuBinderAlive.value = true
        refreshPrivilegeTier()
    }

    private val deadListener = Shizuku.OnBinderDeadListener {
        _shizukuBinderAlive.value = false
        refreshPrivilegeTier()
    }

    private val permissionListener = Shizuku.OnRequestPermissionResultListener { _, grantResult ->
        if (grantResult == PackageManager.PERMISSION_GRANTED) {
            refreshPrivilegeTier()
        }
    }

    fun init(context: Context) {
        try {
            Shizuku.addBinderReceivedListenerSticky(binderListener)
            Shizuku.addBinderDeadListener(deadListener)
            Shizuku.addRequestPermissionResultListener(permissionListener)
        } catch (_: Throwable) {
            // Shizuku not installed on device
        }
        refreshPrivilegeTier()
    }

    fun refreshPrivilegeTier() {
        val hasRoot = try {
            Shell.getShell().isRoot
        } catch (_: Throwable) {
            false
        }

        if (hasRoot) {
            _tier.value = PrivilegeTier.ROOT
            return
        }

        val hasShizuku = try {
            Shizuku.pingBinder() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
        } catch (_: Throwable) {
            false
        }

        _tier.value = if (hasShizuku) PrivilegeTier.SHIZUKU else PrivilegeTier.STANDARD
    }

    fun requestShizukuPermission(): Boolean {
        return try {
            if (!Shizuku.pingBinder()) return false
            if (Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED) {
                refreshPrivilegeTier()
                true
            } else {
                Shizuku.requestPermission(SHIZUKU_REQ_CODE)
                false
            }
        } catch (_: Throwable) {
            false
        }
    }

    /**
     * Executes a shell command using the highest available privilege tier (Root -> Shizuku -> None).
     */
    suspend fun execPrivileged(command: String): CommandResult = withContext(Dispatchers.IO) {
        when (_tier.value) {
            PrivilegeTier.ROOT -> {
                val res = Shell.cmd(command).exec()
                CommandResult(res.isSuccess, res.out.joinToString("\n"), res.err.joinToString("\n"))
            }
            PrivilegeTier.SHIZUKU -> execViaShizuku(command)
            PrivilegeTier.STANDARD -> CommandResult(false, "", "Requires Root or Shizuku")
        }
    }

    private fun execViaShizuku(command: String): CommandResult {
        return try {
            val method = Shizuku::class.java.getDeclaredMethod(
                "newProcess",
                Array<String>::class.java,
                Array<String>::class.java,
                String::class.java
            ).apply { isAccessible = true }

            val process = method.invoke(null, arrayOf("sh", "-c", command), null, null) as Process
            val out = BufferedReader(InputStreamReader(process.inputStream)).readText()
            val err = BufferedReader(InputStreamReader(process.errorStream)).readText()
            val code = process.waitFor()
            CommandResult(code == 0, out.trim(), err.trim())
        } catch (t: Throwable) {
            CommandResult(false, "", t.message ?: "Shizuku exec failed")
        }
    }

    data class CommandResult(
        val success: Boolean,
        val stdout: String,
        val stderr: String
    )
}
