package com.substitute.manager.privilege

import android.content.Context
import androidx.annotation.Keep
import kotlin.system.exitProcess

@Keep
class CommandUserService() : ICommandService.Stub() {

    @Keep
    @Suppress("UNUSED_PARAMETER")
    constructor(context: Context) : this()

    override fun destroy() {
        exitProcess(0)
    }

    override fun getSecureSetting(key: String?): String? {
        if (key.isNullOrBlank()) {
            throw IllegalArgumentException("Setting key must not be blank")
        }
        val result = runProcess("settings", "get", "secure", key)
        if (!result.success) {
            throw IllegalStateException("Failed to read secure setting: $key")
        }
        val value = result.stdout.trim()
        return if (value.isEmpty() || value == "null") null else value
    }

    override fun putSecureSetting(key: String?, value: String?): Boolean {
        if (key.isNullOrBlank() || value == null) return false
        return runProcess("settings", "put", "secure", key, value).success
    }

    override fun deleteSecureSetting(key: String?): Boolean {
        if (key.isNullOrBlank()) return false
        return runProcess("settings", "delete", "secure", key).success
    }

    override fun execCommand(args: Array<out String>?): String {
        if (args == null || args.isEmpty()) return ""
        return runProcess(*args).stdout
    }

    private data class ProcessResult(
        val success: Boolean,
        val stdout: String
    )

    private fun runProcess(vararg args: String): ProcessResult {
        return try {
            val process = ProcessBuilder(*args)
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
            ProcessResult(exitCode == 0, stdout)
        } catch (_: Throwable) {
            ProcessResult(false, "")
        }
    }
}
