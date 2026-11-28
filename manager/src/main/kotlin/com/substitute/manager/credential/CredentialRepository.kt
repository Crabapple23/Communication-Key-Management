package com.substitute.manager.credential

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import com.substitute.manager.privilege.PrivilegeExecutor
import com.substitute.manager.privilege.PrivilegeMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class ServiceProviderInfo(
    val componentName: ComponentName,
    val packageName: String,
    val appName: String,
    val serviceLabel: String
) {
    val flatten: String
        get() = componentName.flattenToString()

    val displayName: String
        get() = if (serviceLabel.isNotBlank() && serviceLabel != appName) {
            "$appName · $serviceLabel"
        } else {
            appName
        }
}

data class UnifiedAppCandidate(
    val packageName: String,
    val appName: String,
    val passkeyProvider: ServiceProviderInfo?,
    val passwordProvider: ServiceProviderInfo?
) {
    val supportsBoth: Boolean
        get() = passkeyProvider != null && passwordProvider != null
}

data class CredentialSnapshot(
    val hasReadFromSystem: Boolean,
    val currentPasskeyRaw: String?,
    val currentPasswordRaw: String?,
    val passkeyProviders: List<ServiceProviderInfo>,
    val passwordProviders: List<ServiceProviderInfo>
) {
    fun resolvePasskeyDisplay(): String? {
        val raw = currentPasskeyRaw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val firstToken = raw.split(":").firstOrNull()?.trim().orEmpty()
        val matched = passkeyProviders.firstOrNull {
            it.flatten == firstToken || it.componentName.flattenToShortString() == firstToken
        }
        return matched?.appName ?: firstToken.substringBefore("/")
    }

    fun resolvePasswordDisplay(): String? {
        val raw = currentPasswordRaw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val matched = passwordProviders.firstOrNull {
            it.flatten == raw || it.componentName.flattenToShortString() == raw
        }
        return matched?.appName ?: raw.substringBefore("/")
    }

    fun buildUnifiedCandidates(): List<UnifiedAppCandidate> {
        val passkeyByPkg = passkeyProviders.associateBy { it.packageName }
        val passwordByPkg = passwordProviders.associateBy { it.packageName }
        val allPackages = (passkeyByPkg.keys + passwordByPkg.keys).distinct()

        return allPackages.map { pkg ->
            val passkey = passkeyByPkg[pkg]
            val password = passwordByPkg[pkg]
            UnifiedAppCandidate(
                packageName = pkg,
                appName = passkey?.appName ?: password?.appName ?: pkg,
                passkeyProvider = passkey,
                passwordProvider = password
            )
        }.sortedWith(
            compareByDescending<UnifiedAppCandidate> { it.supportsBoth }
                .thenBy { it.appName.lowercase() }
        )
    }
}

object CredentialRepository {

    const val KEY_CREDENTIAL_SERVICE = "credential_service"
    const val KEY_CREDENTIAL_SERVICE_PRIMARY = "credential_service_primary"
    const val KEY_AUTOFILL_SERVICE = "autofill_service"

    private const val ACTION_CREDENTIAL_PROVIDER_SERVICE = "android.service.credentials.CredentialProviderService"
    private const val ACTION_SYSTEM_CREDENTIAL_PROVIDER_SERVICE = "android.service.credentials.system.CredentialProviderService"
    private const val PERMISSION_BIND_CREDENTIAL_PROVIDER = "android.permission.BIND_CREDENTIAL_PROVIDER_SERVICE"
    private const val ACTION_AUTOFILL_SERVICE = "android.service.autofill.AutofillService"
    private const val ACTION_CREDENTIAL_PROVIDER_SETTINGS = "android.settings.CREDENTIAL_PROVIDER"

    suspend fun loadInstalledProviders(context: Context): Pair<List<ServiceProviderInfo>, List<ServiceProviderInfo>> =
        withContext(Dispatchers.IO) {
            val pm = context.packageManager
            val standardPasskeys = queryServices(
                pm = pm,
                action = ACTION_CREDENTIAL_PROVIDER_SERVICE,
                requiredPermission = PERMISSION_BIND_CREDENTIAL_PROVIDER
            )
            val systemPasskeys = queryServices(
                pm = pm,
                action = ACTION_SYSTEM_CREDENTIAL_PROVIDER_SERVICE,
                requiredPermission = null
            )
            val passkeys = (standardPasskeys + systemPasskeys)
                .distinctBy { it.flatten }
                .sortedBy { it.appName.lowercase() }

            val passwords = queryServices(
                pm = pm,
                action = ACTION_AUTOFILL_SERVICE,
                requiredPermission = Manifest.permission.BIND_AUTOFILL_SERVICE
            )
            passkeys to passwords
        }

    suspend fun readSnapshot(context: Context, mode: PrivilegeMode): Result<CredentialSnapshot> =
        withContext(Dispatchers.IO) {
            val (passkeys, passwords) = loadInstalledProviders(context)

            val primaryPasskeyResult = PrivilegeExecutor.getSecureSetting(KEY_CREDENTIAL_SERVICE_PRIMARY, mode)
            val enabledPasskeyResult = PrivilegeExecutor.getSecureSetting(KEY_CREDENTIAL_SERVICE, mode)
            val passwordResult = PrivilegeExecutor.getSecureSetting(KEY_AUTOFILL_SERVICE, mode)

            if (primaryPasskeyResult.isFailure && enabledPasskeyResult.isFailure && passwordResult.isFailure) {
                return@withContext Result.failure(
                    passwordResult.exceptionOrNull()
                        ?: primaryPasskeyResult.exceptionOrNull()
                        ?: IllegalStateException("Failed to read system credential settings")
                )
            }

            val currentPasskey = primaryPasskeyResult.getOrNull()
                ?.takeIf { it.isNotBlank() }
                ?: enabledPasskeyResult.getOrNull()?.takeIf { it.isNotBlank() }

            val currentPassword = passwordResult.getOrNull()?.takeIf { it.isNotBlank() }

            Result.success(
                CredentialSnapshot(
                    hasReadFromSystem = true,
                    currentPasskeyRaw = currentPasskey,
                    currentPasswordRaw = currentPassword,
                    passkeyProviders = passkeys,
                    passwordProviders = passwords
                )
            )
        }

    suspend fun setPasskeyProvider(provider: ServiceProviderInfo?, mode: PrivilegeMode): Result<Unit> =
        withContext(Dispatchers.IO) {
            if (provider == null) {
                val r1 = PrivilegeExecutor.deleteSecureSetting(KEY_CREDENTIAL_SERVICE_PRIMARY, mode)
                val r2 = PrivilegeExecutor.deleteSecureSetting(KEY_CREDENTIAL_SERVICE, mode)
                if (r1.isFailure) return@withContext r1
                return@withContext r2
            }

            val flatten = provider.flatten
            val r1 = PrivilegeExecutor.putSecureSetting(KEY_CREDENTIAL_SERVICE_PRIMARY, flatten, mode)
            if (r1.isFailure) return@withContext r1
            PrivilegeExecutor.putSecureSetting(KEY_CREDENTIAL_SERVICE, flatten, mode)
        }

    suspend fun setPasswordManager(provider: ServiceProviderInfo?, mode: PrivilegeMode): Result<Unit> =
        withContext(Dispatchers.IO) {
            if (provider == null) {
                PrivilegeExecutor.deleteSecureSetting(KEY_AUTOFILL_SERVICE, mode)
            } else {
                PrivilegeExecutor.putSecureSetting(KEY_AUTOFILL_SERVICE, provider.flatten, mode)
            }
        }

    suspend fun unifyToApp(candidate: UnifiedAppCandidate, mode: PrivilegeMode): Result<Unit> =
        withContext(Dispatchers.IO) {
            candidate.passkeyProvider?.let {
                val res = setPasskeyProvider(it, mode)
                if (res.isFailure) return@withContext res
            }
            candidate.passwordProvider?.let {
                val res = setPasswordManager(it, mode)
                if (res.isFailure) return@withContext res
            }
            Result.success(Unit)
        }

    suspend fun clearAll(mode: PrivilegeMode): Result<Unit> = withContext(Dispatchers.IO) {
        val r1 = PrivilegeExecutor.deleteSecureSetting(KEY_CREDENTIAL_SERVICE_PRIMARY, mode)
        val r2 = PrivilegeExecutor.deleteSecureSetting(KEY_CREDENTIAL_SERVICE, mode)
        val r3 = PrivilegeExecutor.deleteSecureSetting(KEY_AUTOFILL_SERVICE, mode)
        when {
            r1.isFailure -> r1
            r2.isFailure -> r2
            else -> r3
        }
    }

    fun openSystemCredentialSettings(context: Context): Boolean {
        val candidates = buildList {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                add(Intent(ACTION_CREDENTIAL_PROVIDER_SETTINGS))
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                add(
                    Intent(
                        Settings.ACTION_REQUEST_SET_AUTOFILL_SERVICE,
                        Uri.parse("package:${context.packageName}")
                    )
                )
            }
            add(Intent(Settings.ACTION_SETTINGS))
        }

        for (intent in candidates) {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            val started = runCatching {
                context.startActivity(intent)
                true
            }.getOrDefault(false)
            if (started) return true
        }
        return false
    }

    private fun queryServices(
        pm: PackageManager,
        action: String,
        requiredPermission: String?
    ): List<ServiceProviderInfo> {
        val intent = Intent(action)
        val flags = PackageManager.GET_META_DATA or
            PackageManager.MATCH_DIRECT_BOOT_AWARE or
            PackageManager.MATCH_DIRECT_BOOT_UNAWARE
        val resolved = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.queryIntentServices(intent, PackageManager.ResolveInfoFlags.of(flags.toLong()))
        } else {
            @Suppress("DEPRECATION")
            pm.queryIntentServices(intent, flags)
        }

        return resolved
            .mapNotNull { info ->
                val serviceInfo = info.serviceInfo ?: return@mapNotNull null
                if (requiredPermission != null &&
                    serviceInfo.permission != null &&
                    serviceInfo.permission != requiredPermission
                ) {
                    return@mapNotNull null
                }
                val component = ComponentName(serviceInfo.packageName, serviceInfo.name)
                val appLabel = runCatching {
                    pm.getApplicationLabel(serviceInfo.applicationInfo).toString()
                }.getOrDefault(serviceInfo.packageName)
                val svcLabel = runCatching {
                    info.loadLabel(pm).toString()
                }.getOrDefault(appLabel)

                ServiceProviderInfo(
                    componentName = component,
                    packageName = serviceInfo.packageName,
                    appName = appLabel,
                    serviceLabel = svcLabel
                )
            }
            .distinctBy { it.flatten }
            .sortedBy { it.appName.lowercase() }
    }
}
