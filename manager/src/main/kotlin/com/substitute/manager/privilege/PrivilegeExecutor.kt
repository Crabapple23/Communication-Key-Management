package com.substitute.manager.privilege

import android.content.ComponentName
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.IBinder
import com.substitute.manager.BuildConfig
import com.topjohnwu.superuser.Shell
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import rikka.shizuku.Shizuku

enum class PrivilegeMode(val value: String) {
    AUTO("auto"),
    SHIZUKU("shizuku"),
    ROOT("root");

    companion object {
        fun fromValue(value: String?): PrivilegeMode =
            entries.find { it.value == value } ?: AUTO
    }
}

enum class ActiveBackend {
    SHIZUKU,
    ROOT
}

sealed class PrivilegeStatus {
    data class Ready(val backend: ActiveBackend) : PrivilegeStatus()
    data object ShizukuPermissionRequired : PrivilegeStatus()
    data class Unavailable(val shizukuRunning: Boolean, val rootAvailable: Boolean) : PrivilegeStatus()
}

object PrivilegeExecutor {

    const val SHIZUKU_PERMISSION_REQUEST_CODE = 1001

    private val bindMutex = Mutex()
    @Volatile
    private var cachedService: ICommandService? = null
    private var activeConnection: ServiceConnection? = null

    private fun buildUserServiceArgs(): Shizuku.UserServiceArgs {
        return Shizuku.UserServiceArgs(
            ComponentName(BuildConfig.APPLICATION_ID, CommandUserService::class.java.name)
        )
            .daemon(false)
            .processNameSuffix("privilege")
            .debuggable(BuildConfig.DEBUG)
            .version(BuildConfig.VERSION_CODE)
    }

    fun isShizukuBinderAlive(): Boolean {
        return runCatching { Shizuku.pingBinder() }.getOrDefault(false)
    }

    fun isShizukuPermissionGranted(): Boolean {
        if (!isShizukuBinderAlive()) return false
        return runCatching {
            !Shizuku.isPreV11() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
        }.getOrDefault(false)
    }

    fun requestShizukuPermission(): Boolean {
        if (!isShizukuBinderAlive()) return false
        return runCatching {
            if (Shizuku.isPreV11()) {
                false
            } else {
                Shizuku.requestPermission(SHIZUKU_PERMISSION_REQUEST_CODE)
                true
            }
        }.getOrDefault(false)
    }

    fun isRootAvailable(): Boolean {
        return runCatching {
            Shell.getShell().isRoot
        }.getOrDefault(false)
    }

    suspend fun checkStatus(mode: PrivilegeMode): PrivilegeStatus = withContext(Dispatchers.IO) {
        val shizukuAlive = isShizukuBinderAlive()
        val shizukuGranted = shizukuAlive && isShizukuPermissionGranted()

        when (mode) {
            PrivilegeMode.SHIZUKU -> {
                when {
                    shizukuGranted -> PrivilegeStatus.Ready(ActiveBackend.SHIZUKU)
                    shizukuAlive -> PrivilegeStatus.ShizukuPermissionRequired
                    else -> PrivilegeStatus.Unavailable(shizukuRunning = false, rootAvailable = false)
                }
            }

            PrivilegeMode.ROOT -> {
                val rootOk = isRootAvailable()
                if (rootOk) {
                    PrivilegeStatus.Ready(ActiveBackend.ROOT)
                } else {
                    PrivilegeStatus.Unavailable(shizukuRunning = shizukuAlive, rootAvailable = false)
                }
            }

            PrivilegeMode.AUTO -> {
                if (shizukuGranted) {
                    PrivilegeStatus.Ready(ActiveBackend.SHIZUKU)
                } else {
                    val rootOk = isRootAvailable()
                    when {
                        rootOk -> PrivilegeStatus.Ready(ActiveBackend.ROOT)
                        shizukuAlive -> PrivilegeStatus.ShizukuPermissionRequired
                        else -> PrivilegeStatus.Unavailable(shizukuRunning = false, rootAvailable = false)
                    }
                }
            }
        }
    }

    suspend fun getSecureSetting(key: String, mode: PrivilegeMode): Result<String?> = withContext(Dispatchers.IO) {
        val status = checkStatus(mode)
        if (status !is PrivilegeStatus.Ready) {
            return@withContext Result.failure(IllegalStateException("Privilege unavailable: $status"))
        }

        when (status.backend) {
            ActiveBackend.SHIZUKU -> runCatching {
                val service = ensureShizukuService()
                service.getSecureSetting(key)
            }

            ActiveBackend.ROOT -> runCatching {
                val result = Shell.cmd("settings get secure ${escapeShellArg(key)}").exec()
                if (!result.isSuccess) {
                    error("Root command failed (code=${result.code})")
                }
                val value = result.out.joinToString("\n").trim()
                if (value.isEmpty() || value == "null") null else value
            }
        }
    }

    suspend fun putSecureSetting(key: String, value: String, mode: PrivilegeMode): Result<Unit> =
        withContext(Dispatchers.IO) {
            val status = checkStatus(mode)
            if (status !is PrivilegeStatus.Ready) {
                return@withContext Result.failure(IllegalStateException("Privilege unavailable: $status"))
            }

            when (status.backend) {
                ActiveBackend.SHIZUKU -> runCatching {
                    val service = ensureShizukuService()
                    val ok = service.putSecureSetting(key, value)
                    if (!ok) error("Failed to put secure setting: $key")
                }

                ActiveBackend.ROOT -> runCatching {
                    val cmd = "settings put secure ${escapeShellArg(key)} ${escapeShellArg(value)}"
                    val result = Shell.cmd(cmd).exec()
                    if (!result.isSuccess) {
                        error("Root command failed (code=${result.code})")
                    }
                }
            }
        }

    suspend fun deleteSecureSetting(key: String, mode: PrivilegeMode): Result<Unit> =
        withContext(Dispatchers.IO) {
            val status = checkStatus(mode)
            if (status !is PrivilegeStatus.Ready) {
                return@withContext Result.failure(IllegalStateException("Privilege unavailable: $status"))
            }

            when (status.backend) {
                ActiveBackend.SHIZUKU -> runCatching {
                    val service = ensureShizukuService()
                    val ok = service.deleteSecureSetting(key)
                    if (!ok) error("Failed to delete secure setting: $key")
                }

                ActiveBackend.ROOT -> runCatching {
                    val cmd = "settings delete secure ${escapeShellArg(key)}"
                    val result = Shell.cmd(cmd).exec()
                    if (!result.isSuccess) {
                        error("Root command failed (code=${result.code})")
                    }
                }
            }
        }

    suspend fun execCommand(mode: PrivilegeMode, vararg args: String): Result<String> =
        withContext(Dispatchers.IO) {
            val status = checkStatus(mode)
            if (status !is PrivilegeStatus.Ready) {
                return@withContext Result.failure(IllegalStateException("Privilege unavailable: $status"))
            }

            when (status.backend) {
                ActiveBackend.SHIZUKU -> runCatching {
                    val service = ensureShizukuService()
                    service.execCommand(args) ?: ""
                }

                ActiveBackend.ROOT -> runCatching {
                    val cmd = args.joinToString(" ") { escapeShellArg(it) }
                    val result = Shell.cmd(cmd).exec()
                    result.out.joinToString("\n")
                }
            }
        }

    fun releaseShizukuService() {
        val conn = activeConnection
        cachedService = null
        activeConnection = null
        if (conn != null) {
            runCatching {
                Shizuku.unbindUserService(buildUserServiceArgs(), conn, true)
            }
        }
    }

    private suspend fun ensureShizukuService(): ICommandService = bindMutex.withLock {
        val current = cachedService
        if (current != null && current.asBinder().isBinderAlive) {
            return@withLock current
        }

        val deferred = CompletableDeferred<ICommandService>()
        val connection = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
                val service = ICommandService.Stub.asInterface(binder)
                if (service != null) {
                    cachedService = service
                    if (!deferred.isCompleted) {
                        deferred.complete(service)
                    }
                } else if (!deferred.isCompleted) {
                    deferred.completeExceptionally(IllegalStateException("Invalid Shizuku UserService binder"))
                }
            }

            override fun onServiceDisconnected(name: ComponentName?) {
                cachedService = null
                activeConnection = null
            }
        }

        activeConnection = connection
        withContext(Dispatchers.Main) {
            Shizuku.bindUserService(buildUserServiceArgs(), connection)
        }

        try {
            withTimeout(6_000L) {
                deferred.await()
            }
        } catch (t: Throwable) {
            activeConnection = null
            cachedService = null
            throw t
        }
    }

    private fun escapeShellArg(arg: String): String {
        return "'" + arg.replace("'", "'\\''") + "'"
    }
}
