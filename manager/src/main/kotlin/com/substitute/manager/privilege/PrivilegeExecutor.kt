package com.substitute.manager.privilege

import android.content.ComponentName
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.IBinder
import com.substitute.manager.BuildConfig
import com.substitute.manager.util.AppLogger
import com.topjohnwu.superuser.Shell
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import rikka.shizuku.Shizuku
import java.io.File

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

enum class RootProvider(val displayName: String) {
    MAGISK("Magisk"),
    KERNEL_SU("KernelSU"),
    APATCH("APatch"),
    GENERIC("Root")
}

sealed class PrivilegeStatus {
    data class Ready(
        val backend: ActiveBackend,
        val rootProvider: RootProvider? = null
    ) : PrivilegeStatus()

    data object ShizukuPermissionRequired : PrivilegeStatus()
    data class Unavailable(val shizukuRunning: Boolean, val rootAvailable: Boolean) : PrivilegeStatus()
}

object PrivilegeExecutor {

    private const val TAG = "PrivilegeExec"
    const val SHIZUKU_PERMISSION_REQUEST_CODE = 1001
    private const val ROOT_FAILURE_COOLDOWN_MS = 30_000L

    private val FALLBACK_SU_PATHS = listOf(
        "su",
        "/system/bin/su",
        "/system/xbin/su",
        "/sbin/su",
        "/debug_ramdisk/su",
        "/data/adb/ksu/bin/su",
        "/data/adb/ap/bin/su"
    )

    private val bindMutex = Mutex()
    private val rootMutex = Mutex()

    @Volatile
    private var cachedService: ICommandService? = null
    private var activeConnection: ServiceConnection? = null

    @Volatile
    private var cachedRootProvider: RootProvider? = null

    @Volatile
    private var activeSuBinary: String = "su"

    @Volatile
    private var directSuReady: Boolean = false

    @Volatile
    private var lastRootFailureAtMs: Long = 0L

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

    suspend fun ensureRootShell(forceRetry: Boolean = false): Boolean = rootMutex.withLock {
        if (forceRetry) {
            directSuReady = false
            lastRootFailureAtMs = 0L
        }

        val existing = Shell.getCachedShell()
        if (existing != null && existing.isAlive && existing.isRoot) {
            directSuReady = false
            lastRootFailureAtMs = 0L
            if (cachedRootProvider == null) {
                cachedRootProvider = detectRootProvider()
            }
            return@withLock true
        }

        if (!forceRetry && directSuReady) {
            return@withLock true
        }

        if (!forceRetry && lastRootFailureAtMs > 0L &&
            System.currentTimeMillis() - lastRootFailureAtMs < ROOT_FAILURE_COOLDOWN_MS
        ) {
            return@withLock false
        }

        // If libsu cached a non-root shell (common on KernelSU / APatch before allowlist grant),
        // close it so the next check can acquire a real root shell.
        if (existing != null && (!existing.isRoot || !existing.isAlive || forceRetry)) {
            runCatching { existing.close() }
        }

        // 1. Standard libsu default root shell (works with Magisk, KernelSU, APatch when `su` is in PATH)
        val defaultShell = runCatching { Shell.getShell() }.getOrNull()
        if (defaultShell != null && defaultShell.isRoot) {
            activeSuBinary = "su"
            directSuReady = false
            lastRootFailureAtMs = 0L
            cachedRootProvider = detectRootProvider()
            AppLogger.log(TAG, "Root granted via default libsu shell: provider=${cachedRootProvider?.displayName}")
            return@withLock true
        }

        // Close failed non-root default shell so future retries stay clean
        if (defaultShell != null && !defaultShell.isRoot) {
            runCatching { defaultShell.close() }
        }

        // 2. Fallback: probe explicit su paths used by Magisk / KernelSU / APatch
        for (suPath in FALLBACK_SU_PATHS) {
            if (suPath != "su" && !File(suPath).exists()) continue
            val probe = runDirectSu(suPath, "id -u")
            if (probe.first && probe.second.trim() == "0") {
                activeSuBinary = suPath
                directSuReady = true
                lastRootFailureAtMs = 0L
                cachedRootProvider = detectRootProviderDirect(suPath)
                AppLogger.log(TAG, "Root granted via direct su path=$suPath, provider=${cachedRootProvider?.displayName}")
                return@withLock true
            }
        }

        directSuReady = false
        cachedRootProvider = null
        lastRootFailureAtMs = System.currentTimeMillis()
        AppLogger.log(TAG, "Root check failed across libsu and fallback su paths")
        false
    }

    suspend fun checkStatus(mode: PrivilegeMode, forceRetryRoot: Boolean = false): PrivilegeStatus =
        withContext(Dispatchers.IO) {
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
                    val rootOk = ensureRootShell(forceRetry = forceRetryRoot)
                    if (rootOk) {
                        PrivilegeStatus.Ready(ActiveBackend.ROOT, cachedRootProvider ?: RootProvider.GENERIC)
                    } else {
                        PrivilegeStatus.Unavailable(shizukuRunning = shizukuAlive, rootAvailable = false)
                    }
                }

                PrivilegeMode.AUTO -> {
                    when {
                        shizukuGranted -> PrivilegeStatus.Ready(ActiveBackend.SHIZUKU)
                        shizukuAlive -> PrivilegeStatus.ShizukuPermissionRequired
                        else -> {
                            val rootOk = ensureRootShell(forceRetry = forceRetryRoot)
                            if (rootOk) {
                                PrivilegeStatus.Ready(ActiveBackend.ROOT, cachedRootProvider ?: RootProvider.GENERIC)
                            } else {
                                PrivilegeStatus.Unavailable(shizukuRunning = false, rootAvailable = false)
                            }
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
                val (ok, output) = runRootCommand("settings get secure ${escapeShellArg(key)}")
                if (!ok) error("Root command failed while reading $key")
                val value = output.trim()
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
                    val (ok, _) = runRootCommand(cmd)
                    if (!ok) error("Root command failed while writing $key")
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
                    val (ok, _) = runRootCommand(cmd)
                    if (!ok) error("Root command failed while deleting $key")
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
                    val (_, output) = runRootCommand(cmd)
                    output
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

    private fun runRootCommand(command: String): Pair<Boolean, String> {
        val cached = Shell.getCachedShell()
        if (cached != null && cached.isAlive && cached.isRoot) {
            val res = Shell.cmd(command).exec()
            return res.isSuccess to res.out.joinToString("\n")
        }
        return runDirectSu(activeSuBinary, command)
    }

    private fun runDirectSu(suBinary: String, command: String): Pair<Boolean, String> {
        return try {
            val process = ProcessBuilder(suBinary, "-c", command)
                .redirectErrorStream(false)
                .start()
            val stderrDrain = Thread {
                runCatching {
                    process.errorStream.bufferedReader().use { it.readText() }
                }
            }.apply {
                isDaemon = true
                start()
            }
            val stdout = process.inputStream.bufferedReader().use { it.readText() }
            val exitCode = process.waitFor()
            runCatching { stderrDrain.join(1_000L) }
            (exitCode == 0) to stdout
        } catch (_: Throwable) {
            false to ""
        }
    }

    private fun detectRootProvider(): RootProvider {
        val probeCmd =
            "su -v 2>/dev/null; echo '---'; su -V 2>/dev/null; echo '---'; " +
                "[ -d /data/adb/ap ] && echo 'DIR_APATCH'; " +
                "[ -d /data/adb/ksu ] && echo 'DIR_KSU'; " +
                "[ -d /data/adb/magisk ] && echo 'DIR_MAGISK'"
        val out = runCatching { Shell.cmd(probeCmd).exec().out.joinToString("\n") }.getOrDefault("")
        return parseRootProvider(out)
    }

    private fun detectRootProviderDirect(suBinary: String): RootProvider {
        val probeCmd =
            "${escapeShellArg(suBinary)} -v 2>/dev/null; echo '---'; " +
                "[ -d /data/adb/ap ] && echo 'DIR_APATCH'; " +
                "[ -d /data/adb/ksu ] && echo 'DIR_KSU'; " +
                "[ -d /data/adb/magisk ] && echo 'DIR_MAGISK'"
        val (_, out) = runDirectSu(suBinary, probeCmd)
        return parseRootProvider(out)
    }

    private fun parseRootProvider(raw: String): RootProvider {
        val lower = raw.lowercase()
        val provider = when {
            lower.contains("apatch") || lower.contains("apd") -> RootProvider.APATCH
            lower.contains("kernelsu") || lower.contains("ksu") -> RootProvider.KERNEL_SU
            lower.contains("magisk") -> RootProvider.MAGISK
            raw.contains("DIR_APATCH") -> RootProvider.APATCH
            raw.contains("DIR_KSU") -> RootProvider.KERNEL_SU
            raw.contains("DIR_MAGISK") -> RootProvider.MAGISK
            else -> RootProvider.GENERIC
        }
        AppLogger.log(TAG, "Root probe -> ${provider.displayName} (raw=${raw.replace("\n", " | ").take(200)})")
        return provider
    }

    private suspend fun ensureShizukuService(): ICommandService = bindMutex.withLock {
        val current = cachedService
        if (current != null && current.asBinder().isBinderAlive) {
            return@withLock current
        }

        val args = buildUserServiceArgs()
        val deferred = CompletableDeferred<ICommandService>()
        val connection = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
                val service = ICommandService.Stub.asInterface(binder)
                if (deferred.isCompleted) {
                    runCatching { Shizuku.unbindUserService(args, this, true) }
                    return
                }
                if (service != null) {
                    cachedService = service
                    if (!deferred.complete(service)) {
                        if (cachedService === service) {
                            cachedService = null
                        }
                        runCatching { Shizuku.unbindUserService(args, this, true) }
                    }
                } else {
                    deferred.completeExceptionally(IllegalStateException("Invalid Shizuku UserService binder"))
                }
            }

            override fun onServiceDisconnected(name: ComponentName?) {
                if (activeConnection === this) {
                    cachedService = null
                    activeConnection = null
                }
            }
        }

        activeConnection = connection
        withContext(Dispatchers.Main) {
            Shizuku.bindUserService(args, connection)
        }

        try {
            withTimeout(6_000L) {
                deferred.await()
            }
        } catch (t: Throwable) {
            if (activeConnection === connection) {
                activeConnection = null
                cachedService = null
            }
            runCatching { Shizuku.unbindUserService(args, connection, true) }
            throw t
        }
    }

    private fun escapeShellArg(arg: String): String {
        return "'" + arg.replace("'", "'\\''") + "'"
    }
}
