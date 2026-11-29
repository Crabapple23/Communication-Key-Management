package com.substitute.manager.credential

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import com.substitute.manager.privilege.PrivilegeExecutor
import com.substitute.manager.privilege.PrivilegeMode
import com.substitute.manager.util.AppLogger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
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

data class AccessibilityServiceEntry(
    val provider: ServiceProviderInfo,
    val enabled: Boolean
)

data class CredentialSnapshot(
    val hasReadFromSystem: Boolean,
    val hasReadPasskeyFromSystem: Boolean = hasReadFromSystem,
    val currentPasskeyRaw: String?,
    val currentPasswordRaw: String?,
    val passkeyProviders: List<ServiceProviderInfo>,
    val passwordProviders: List<ServiceProviderInfo>,
    val accessibilityEntries: List<AccessibilityServiceEntry> = emptyList()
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
        val currentPasskeyToken = currentPasskeyRaw?.split(":")?.firstOrNull()?.trim().orEmpty()
        val currentPasswordToken = currentPasswordRaw?.trim().orEmpty()

        val passkeyByPkg = passkeyProviders
            .groupBy { it.packageName }
            .mapValues { (_, list) ->
                list.firstOrNull {
                    it.flatten == currentPasskeyToken || it.componentName.flattenToShortString() == currentPasskeyToken
                } ?: list.first()
            }
        val passwordByPkg = passwordProviders
            .groupBy { it.packageName }
            .mapValues { (_, list) ->
                list.firstOrNull {
                    it.flatten == currentPasswordToken || it.componentName.flattenToShortString() == currentPasswordToken
                } ?: list.first()
            }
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

    private const val TAG = "CredentialRepo"

    const val KEY_CREDENTIAL_SERVICE = "credential_service"
    const val KEY_CREDENTIAL_SERVICE_PRIMARY = "credential_service_primary"
    const val KEY_AUTOFILL_SERVICE = "autofill_service"
    const val KEY_ENABLED_ACCESSIBILITY_SERVICES = "enabled_accessibility_services"
    const val KEY_ACCESSIBILITY_ENABLED = "accessibility_enabled"

    private const val ACTION_CREDENTIAL_PROVIDER_SERVICE = "android.service.credentials.CredentialProviderService"
    private const val ACTION_AUTOFILL_SERVICE = "android.service.autofill.AutofillService"
    private const val ACTION_ACCESSIBILITY_SERVICE = "android.accessibilityservice.AccessibilityService"
    private const val ACTION_CREDENTIAL_PROVIDER_SETTINGS = "android.settings.CREDENTIAL_PROVIDER"

    private val KNOWN_PASSWORD_MANAGER_PACKAGES = setOf(
        "com.x8bit.bitwarden",
        "com.x8bit.bitwarden.beta",
        "com.kunzisoft.keepass.free",
        "com.kunzisoft.keepass.libre",
        "com.kunzisoft.keepass.pro",
        "keepass2android.keepass2android",
        "keepass2android.keepass2android_nonet",
        "com.onepassword.android",
        "com.agilebits.onepassword",
        "io.enpass.app",
        "proton.android.pass",
        "com.dashlane",
        "com.lastpass.lpandroid",
        "com.nordpass.android.app.password.manager",
        "com.callpod.android_apps.keeper",
        "com.roboform.android"
    )

    private val COMPONENT_REGEX = Regex("""([a-zA-Z][a-zA-Z0-9_]*(?:\.[a-zA-Z0-9_]+)+)/(\.?[a-zA-Z0-9_.$]+)""")

    suspend fun loadInstalledProviders(
        context: Context,
        privilegeMode: PrivilegeMode? = null,
        currentPasskeyRaw: String? = null,
        currentPasswordRaw: String? = null
    ): Pair<List<ServiceProviderInfo>, List<ServiceProviderInfo>> =
        withContext(Dispatchers.IO) {
            val pm = context.packageManager

            val localPasskeys = queryLocalServices(pm, ACTION_CREDENTIAL_PROVIDER_SERVICE)
            val localPasswords = queryLocalServices(pm, ACTION_AUTOFILL_SERVICE)

            AppLogger.log(
                TAG,
                "Local PM query -> passkeys=${localPasskeys.size} ${localPasskeys.map { it.flatten }}, " +
                    "passwords=${localPasswords.size} ${localPasswords.map { it.flatten }}"
            )

            val privilegedPasskeys = mutableListOf<ServiceProviderInfo>()
            val privilegedPasswords = mutableListOf<ServiceProviderInfo>()

            if (privilegeMode != null) {
                coroutineScope {
                    val pkDeferred = async {
                        queryPrivilegedServices(pm, privilegeMode, ACTION_CREDENTIAL_PROVIDER_SERVICE)
                    }
                    val pwDeferred = async {
                        queryPrivilegedServices(pm, privilegeMode, ACTION_AUTOFILL_SERVICE)
                    }
                    privilegedPasskeys += pkDeferred.await()
                    privilegedPasswords += pwDeferred.await()
                }
            }

            val currentPasskeyEntries = parseRawComponents(pm, currentPasskeyRaw)
            val currentPasswordEntries = parseRawComponents(pm, currentPasswordRaw)

            val mergedPasskeys = (localPasskeys + privilegedPasskeys + currentPasskeyEntries)
                .distinctBy { it.flatten }
                .sortedBy { it.appName.lowercase() }

            val mergedPasswords = (localPasswords + privilegedPasswords + currentPasswordEntries)
                .distinctBy { it.flatten }
                .sortedBy { it.appName.lowercase() }

            AppLogger.log(
                TAG,
                "Merged providers -> passkeys=${mergedPasskeys.size} ${mergedPasskeys.map { it.flatten }}, " +
                    "passwords=${mergedPasswords.size} ${mergedPasswords.map { it.flatten }}"
            )

            mergedPasskeys to mergedPasswords
        }

    suspend fun readFastLocalSnapshot(context: Context): CredentialSnapshot =
        withContext(Dispatchers.IO) {
            val resolver = context.contentResolver
            val primaryPasskey = runCatching {
                Settings.Secure.getString(resolver, KEY_CREDENTIAL_SERVICE_PRIMARY)
            }.getOrNull()?.takeIf { it.isNotBlank() }
            val enabledPasskey = runCatching {
                Settings.Secure.getString(resolver, KEY_CREDENTIAL_SERVICE)
            }.getOrNull()?.takeIf { it.isNotBlank() }
            val currentPasskey = primaryPasskey ?: enabledPasskey
            val currentPassword = runCatching {
                Settings.Secure.getString(resolver, KEY_AUTOFILL_SERVICE)
            }.getOrNull()?.takeIf { it.isNotBlank() }
            val enabledA11yRaw = runCatching {
                Settings.Secure.getString(resolver, KEY_ENABLED_ACCESSIBILITY_SERVICES)
            }.getOrNull().orEmpty()

            val pm = context.packageManager
            val passkeys = (queryLocalServices(pm, ACTION_CREDENTIAL_PROVIDER_SERVICE) +
                parseRawComponents(pm, currentPasskey))
                .distinctBy { it.flatten }
                .sortedBy { it.appName.lowercase() }
            val passwords = (queryLocalServices(pm, ACTION_AUTOFILL_SERVICE) +
                parseRawComponents(pm, currentPassword))
                .distinctBy { it.flatten }
                .sortedBy { it.appName.lowercase() }

            val allowedPackages = (
                passkeys.map { it.packageName } +
                    passwords.map { it.packageName } +
                    KNOWN_PASSWORD_MANAGER_PACKAGES
                ).toSet()
            val enabledSet = enabledA11yRaw.split(":").map { it.trim() }.filter { it.isNotEmpty() }.toSet()
            val a11yEntries = queryLocalServices(pm, ACTION_ACCESSIBILITY_SERVICE, allowedPackages)
                .distinctBy { it.flatten }
                .sortedBy { it.appName.lowercase() }
                .map { svc ->
                    AccessibilityServiceEntry(
                        provider = svc,
                        enabled = svc.flatten in enabledSet || svc.componentName.flattenToShortString() in enabledSet
                    )
                }

            AppLogger.log(
                TAG,
                "Fast local preload -> passkey=$currentPasskey, password=$currentPassword, a11y=${a11yEntries.size}"
            )

            CredentialSnapshot(
                hasReadFromSystem = true,
                hasReadPasskeyFromSystem = currentPasskey != null,
                currentPasskeyRaw = currentPasskey,
                currentPasswordRaw = currentPassword,
                passkeyProviders = passkeys,
                passwordProviders = passwords,
                accessibilityEntries = a11yEntries
            )
        }

    suspend fun readSnapshot(context: Context, mode: PrivilegeMode): Result<CredentialSnapshot> =
        withContext(Dispatchers.IO) {
            AppLogger.log(TAG, "readSnapshot start (mode=$mode)")

            val (primaryPasskeyResult, enabledPasskeyResult, passwordResult, enabledA11yResult) = coroutineScope {
                val d1 = async { PrivilegeExecutor.getSecureSetting(KEY_CREDENTIAL_SERVICE_PRIMARY, mode) }
                val d2 = async { PrivilegeExecutor.getSecureSetting(KEY_CREDENTIAL_SERVICE, mode) }
                val d3 = async { PrivilegeExecutor.getSecureSetting(KEY_AUTOFILL_SERVICE, mode) }
                val d4 = async { PrivilegeExecutor.getSecureSetting(KEY_ENABLED_ACCESSIBILITY_SERVICES, mode) }
                Quad(d1.await(), d2.await(), d3.await(), d4.await())
            }

            AppLogger.log(
                TAG,
                "Secure settings -> primary=${primaryPasskeyResult.getOrNull()} (err=${primaryPasskeyResult.exceptionOrNull()?.message}), " +
                    "credential_service=${enabledPasskeyResult.getOrNull()} (err=${enabledPasskeyResult.exceptionOrNull()?.message}), " +
                    "autofill_service=${passwordResult.getOrNull()} (err=${passwordResult.exceptionOrNull()?.message})"
            )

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

            val (passkeys, passwords) = loadInstalledProviders(
                context = context,
                privilegeMode = mode,
                currentPasskeyRaw = currentPasskey,
                currentPasswordRaw = currentPassword
            )

            val accessibilityEntries = loadPasswordManagerAccessibilityServices(
                context = context,
                mode = mode,
                credentialPackages = (passkeys.map { it.packageName } + passwords.map { it.packageName }).toSet(),
                enabledAccessibilityRaw = enabledA11yResult.getOrNull().orEmpty()
            )

            Result.success(
                CredentialSnapshot(
                    hasReadFromSystem = true,
                    currentPasskeyRaw = currentPasskey,
                    currentPasswordRaw = currentPassword,
                    passkeyProviders = passkeys,
                    passwordProviders = passwords,
                    accessibilityEntries = accessibilityEntries
                )
            )
        }

    private data class Quad<A, B, C, D>(val first: A, val second: B, val third: C, val fourth: D)

    suspend fun setPasskeyProvider(provider: ServiceProviderInfo?, mode: PrivilegeMode): Result<Unit> =
        withContext(Dispatchers.IO) {
            AppLogger.log(TAG, "setPasskeyProvider -> ${provider?.flatten ?: "NONE"}")
            if (provider == null) {
                val r1 = PrivilegeExecutor.deleteSecureSetting(KEY_CREDENTIAL_SERVICE_PRIMARY, mode)
                val r2 = PrivilegeExecutor.deleteSecureSetting(KEY_CREDENTIAL_SERVICE, mode)
                if (r1.isFailure) return@withContext r1
                return@withContext r2
            }

            val previousPrimary = PrivilegeExecutor.getSecureSetting(KEY_CREDENTIAL_SERVICE_PRIMARY, mode)
                .getOrElse { return@withContext Result.failure(it) }
            val currentEnabledRaw = PrivilegeExecutor.getSecureSetting(KEY_CREDENTIAL_SERVICE, mode)
                .getOrElse { return@withContext Result.failure(it) }
                .orEmpty()

            val fullName = provider.flatten
            val shortName = provider.componentName.flattenToShortString()
            val mergedEnabled = buildList {
                add(fullName)
                currentEnabledRaw
                    .split(":")
                    .map { it.trim() }
                    .filter { it.isNotEmpty() && it != fullName && it != shortName }
                    .forEach { add(it) }
            }.joinToString(":")

            val r1 = PrivilegeExecutor.putSecureSetting(KEY_CREDENTIAL_SERVICE_PRIMARY, fullName, mode)
            if (r1.isFailure) return@withContext r1

            val r2 = PrivilegeExecutor.putSecureSetting(KEY_CREDENTIAL_SERVICE, mergedEnabled, mode)
            if (r2.isFailure) {
                if (previousPrimary.isNullOrBlank()) {
                    PrivilegeExecutor.deleteSecureSetting(KEY_CREDENTIAL_SERVICE_PRIMARY, mode)
                } else {
                    PrivilegeExecutor.putSecureSetting(KEY_CREDENTIAL_SERVICE_PRIMARY, previousPrimary, mode)
                }
            }
            r2
        }

    suspend fun setPasswordManager(provider: ServiceProviderInfo?, mode: PrivilegeMode): Result<Unit> =
        withContext(Dispatchers.IO) {
            AppLogger.log(TAG, "setPasswordManager -> ${provider?.flatten ?: "NONE"}")
            if (provider == null) {
                PrivilegeExecutor.deleteSecureSetting(KEY_AUTOFILL_SERVICE, mode)
            } else {
                PrivilegeExecutor.putSecureSetting(KEY_AUTOFILL_SERVICE, provider.flatten, mode)
            }
        }

    suspend fun unifyToApp(candidate: UnifiedAppCandidate, mode: PrivilegeMode): Result<Unit> =
        withContext(Dispatchers.IO) {
            AppLogger.log(
                TAG,
                "unifyToApp -> pkg=${candidate.packageName}, passkey=${candidate.passkeyProvider?.flatten}, password=${candidate.passwordProvider?.flatten}"
            )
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
        AppLogger.log(TAG, "clearAll")
        val r1 = PrivilegeExecutor.deleteSecureSetting(KEY_CREDENTIAL_SERVICE_PRIMARY, mode)
        val r2 = PrivilegeExecutor.deleteSecureSetting(KEY_CREDENTIAL_SERVICE, mode)
        val r3 = PrivilegeExecutor.deleteSecureSetting(KEY_AUTOFILL_SERVICE, mode)
        when {
            r1.isFailure -> r1
            r2.isFailure -> r2
            else -> r3
        }
    }

    suspend fun setAccessibilityServiceEnabled(
        provider: ServiceProviderInfo,
        enabled: Boolean,
        mode: PrivilegeMode
    ): Result<Unit> = withContext(Dispatchers.IO) {
        AppLogger.log(TAG, "setAccessibilityServiceEnabled -> ${provider.flatten} enabled=$enabled")
        val currentRaw = PrivilegeExecutor.getSecureSetting(KEY_ENABLED_ACCESSIBILITY_SERVICES, mode)
            .getOrElse { return@withContext Result.failure(it) }
            .orEmpty()

        val existingTokens = currentRaw
            .split(":")
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .toMutableList()

        val fullName = provider.flatten
        val shortName = provider.componentName.flattenToShortString()

        if (enabled) {
            val alreadyPresent = existingTokens.any { it == fullName || it == shortName }
            if (!alreadyPresent) {
                existingTokens.add(fullName)
            }
            val putList = PrivilegeExecutor.putSecureSetting(
                KEY_ENABLED_ACCESSIBILITY_SERVICES,
                existingTokens.joinToString(":"),
                mode
            )
            if (putList.isFailure) return@withContext putList
            PrivilegeExecutor.putSecureSetting(KEY_ACCESSIBILITY_ENABLED, "1", mode)
        } else {
            existingTokens.removeAll { it == fullName || it == shortName }
            if (existingTokens.isEmpty()) {
                val deleteList = PrivilegeExecutor.deleteSecureSetting(KEY_ENABLED_ACCESSIBILITY_SERVICES, mode)
                if (deleteList.isFailure) return@withContext deleteList
                PrivilegeExecutor.putSecureSetting(KEY_ACCESSIBILITY_ENABLED, "0", mode)
            } else {
                PrivilegeExecutor.putSecureSetting(
                    KEY_ENABLED_ACCESSIBILITY_SERVICES,
                    existingTokens.joinToString(":"),
                    mode
                )
            }
        }
    }

    fun openSystemAccessibilitySettings(context: Context): Boolean {
        val candidates = listOf(
            Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS),
            Intent(Settings.ACTION_SETTINGS)
        )
        for (intent in candidates) {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            val started = runCatching {
                context.startActivity(intent)
                true
            }.getOrDefault(false)
            if (started) {
                AppLogger.log(TAG, "Opened system accessibility settings: ${intent.action}")
                return true
            }
        }
        return false
    }

    private suspend fun loadPasswordManagerAccessibilityServices(
        context: Context,
        mode: PrivilegeMode,
        credentialPackages: Set<String>,
        enabledAccessibilityRaw: String
    ): List<AccessibilityServiceEntry> {
        val pm = context.packageManager
        val allowedPackages = credentialPackages + KNOWN_PASSWORD_MANAGER_PACKAGES

        val localServices = queryLocalServices(pm, ACTION_ACCESSIBILITY_SERVICE, allowedPackages)
        val privilegedServices = queryPrivilegedServices(pm, mode, ACTION_ACCESSIBILITY_SERVICE, allowedPackages)

        val candidateServices = (localServices + privilegedServices)
            .distinctBy { it.flatten }
            .sortedBy { it.appName.lowercase() }

        val enabledSet = enabledAccessibilityRaw.split(":").map { it.trim() }.filter { it.isNotEmpty() }.toSet()

        val entries = candidateServices.map { svc ->
            val isEnabled = svc.flatten in enabledSet || svc.componentName.flattenToShortString() in enabledSet
            AccessibilityServiceEntry(provider = svc, enabled = isEnabled)
        }

        AppLogger.log(
            TAG,
            "Password manager accessibility services -> count=${entries.size} ${entries.map { "${it.provider.flatten}=${it.enabled}" }}"
        )
        return entries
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
            if (started) {
                AppLogger.log(TAG, "Opened system settings: ${intent.action}")
                return true
            }
        }
        return false
    }

    private fun queryLocalServices(
        pm: PackageManager,
        action: String,
        packageFilter: Set<String>? = null
    ): List<ServiceProviderInfo> {
        val intent = Intent(action)
        val flags = PackageManager.GET_META_DATA or
            PackageManager.MATCH_DIRECT_BOOT_AWARE or
            PackageManager.MATCH_DIRECT_BOOT_UNAWARE
        val resolved = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.queryIntentServices(intent, PackageManager.ResolveInfoFlags.of(flags.toLong()))
            } else {
                @Suppress("DEPRECATION")
                pm.queryIntentServices(intent, flags)
            }
        }.getOrElse { err ->
            AppLogger.log(TAG, "Local queryIntentServices($action) error: ${err.message}")
            emptyList()
        }

        return resolved
            .mapNotNull { info ->
                val serviceInfo = info.serviceInfo ?: return@mapNotNull null
                if (packageFilter != null && serviceInfo.packageName !in packageFilter) {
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
    }

    private suspend fun queryPrivilegedServices(
        pm: PackageManager,
        mode: PrivilegeMode,
        action: String,
        packageFilter: Set<String>? = null
    ): List<ServiceProviderInfo> {
        val out = PrivilegeExecutor.execCommand(
            mode,
            "cmd", "package", "query-services", "--brief", "-a", action
        ).getOrElse { err ->
            AppLogger.log(TAG, "cmd package query-services($action) failed: ${err.message}")
            ""
        }
        val preview = out.trim().replace("\n", " | ").take(400)
        AppLogger.log(TAG, "cmd package query-services($action) raw: ${preview.ifEmpty { "<empty>" }}")
        if (out.isBlank()) return emptyList()

        return extractComponents(out)
            .filter { packageFilter == null || it.packageName in packageFilter }
            .map { buildProviderInfo(pm, it) }
    }

    private fun parseRawComponents(pm: PackageManager, raw: String?): List<ServiceProviderInfo> {
        if (raw.isNullOrBlank()) return emptyList()
        return raw.split(":")
            .mapNotNull { token -> ComponentName.unflattenFromString(token.trim()) }
            .map { buildProviderInfo(pm, it) }
    }

    private fun extractComponents(text: String): List<ComponentName> {
        return COMPONENT_REGEX.findAll(text)
            .mapNotNull { match ->
                val raw = "${match.groupValues[1]}/${match.groupValues[2]}"
                ComponentName.unflattenFromString(raw)
            }
            .distinctBy { it.flattenToString() }
            .toList()
    }

    private fun buildProviderInfo(pm: PackageManager, component: ComponentName): ServiceProviderInfo {
        val pkg = component.packageName
        val appLabel = runCatching {
            val appInfo = pm.getApplicationInfo(pkg, 0)
            pm.getApplicationLabel(appInfo).toString()
        }.getOrDefault(pkg)

        val svcLabel = runCatching {
            val svcInfo = pm.getServiceInfo(component, 0)
            svcInfo.loadLabel(pm).toString()
        }.getOrDefault(appLabel)

        return ServiceProviderInfo(
            componentName = component,
            packageName = pkg,
            appName = appLabel,
            serviceLabel = svcLabel
        )
    }
}
