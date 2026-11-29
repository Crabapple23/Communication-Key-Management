package com.substitute.manager.ui.features.switcher

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.substitute.manager.R
import com.substitute.manager.credential.AccessibilityServiceEntry
import com.substitute.manager.credential.CredentialRepository
import com.substitute.manager.credential.CredentialSnapshot
import com.substitute.manager.credential.ServiceProviderInfo
import com.substitute.manager.credential.UnifiedAppCandidate
import com.substitute.manager.privilege.PrivilegeExecutor
import com.substitute.manager.privilege.PrivilegeMode
import com.substitute.manager.privilege.PrivilegeStatus
import com.substitute.manager.ui.theme.ThemePreferences
import com.substitute.manager.util.AppLogger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

data class SwitcherUiState(
    val privilegeStatus: PrivilegeStatus = PrivilegeStatus.Unavailable(
        shizukuRunning = false,
        rootAvailable = false
    ),
    val privilegeMode: PrivilegeMode = PrivilegeMode.AUTO,
    val isLoading: Boolean = false,
    val snapshot: CredentialSnapshot = CredentialSnapshot(
        hasReadFromSystem = false,
        currentPasskeyRaw = null,
        currentPasswordRaw = null,
        passkeyProviders = emptyList(),
        passwordProviders = emptyList()
    ),
    val message: String? = null
)

class SwitcherViewModel(application: Application) : AndroidViewModel(application) {

    private val _uiState = MutableStateFlow(
        SwitcherUiState(privilegeMode = ThemePreferences.privilegeMode.value)
    )
    val uiState: StateFlow<SwitcherUiState> = _uiState.asStateFlow()

    private val writeMutex = Mutex()
    private var refreshJob: Job? = null
    private var lastRefreshTimeMs: Long = 0L

    init {
        refresh(force = false)
    }

    fun refresh(force: Boolean = false) {
        if (writeMutex.isLocked) return
        val now = System.currentTimeMillis()
        if (!force && refreshJob?.isActive == true) return
        if (!force && now - lastRefreshTimeMs < 400L) return
        lastRefreshTimeMs = now

        val context = getApplication<Application>()
        val mode = ThemePreferences.privilegeMode.value
        refreshJob?.cancel()
        refreshJob = viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, privilegeMode = mode) }

            val status = PrivilegeExecutor.checkStatus(mode, forceRetryRoot = force)
            AppLogger.log("SwitcherVM", "refresh status=$status mode=$mode force=$force")
            if (status is PrivilegeStatus.Ready) {
                if (!_uiState.value.snapshot.hasReadFromSystem) {
                    val fastSnapshot = CredentialRepository.readFastLocalSnapshot(context)
                    _uiState.update {
                        it.copy(
                            privilegeStatus = status,
                            snapshot = fastSnapshot
                        )
                    }
                }

                val readResult = CredentialRepository.readSnapshot(context, mode)
                readResult.onSuccess { snapshot ->
                    _uiState.update {
                        it.copy(
                            privilegeStatus = status,
                            isLoading = false,
                            snapshot = snapshot
                        )
                    }
                }.onFailure { err ->
                    val (passkeys, passwords) = CredentialRepository.loadInstalledProviders(context)
                    _uiState.update {
                        it.copy(
                            privilegeStatus = status,
                            isLoading = false,
                            snapshot = it.snapshot.copy(
                                hasReadFromSystem = false,
                                hasReadPasskeyFromSystem = false,
                                passkeyProviders = passkeys,
                                passwordProviders = passwords
                            ),
                            message = context.getString(R.string.read_failed, err.localizedMessage ?: "")
                        )
                    }
                }
            } else {
                val (passkeys, passwords) = CredentialRepository.loadInstalledProviders(context)
                _uiState.update {
                    it.copy(
                        privilegeStatus = status,
                        isLoading = false,
                        snapshot = it.snapshot.copy(
                            hasReadFromSystem = false,
                            hasReadPasskeyFromSystem = false,
                            passkeyProviders = passkeys,
                            passwordProviders = passwords
                        )
                    )
                }
            }
        }
    }

    fun requestShizukuPermission() {
        val context = getApplication<Application>()
        val started = PrivilegeExecutor.requestShizukuPermission()
        if (!started) {
            _uiState.update {
                it.copy(message = context.getString(R.string.shizuku_not_running_hint))
            }
        }
    }

    fun setPasskeyProvider(provider: ServiceProviderInfo?) {
        val context = getApplication<Application>()
        launchWrite { mode ->
            val result = CredentialRepository.setPasskeyProvider(provider, mode)
            val msg = if (provider == null) {
                context.getString(R.string.passkey_cleared)
            } else {
                context.getString(R.string.passkey_updated, provider.appName)
            }
            result to msg
        }
    }

    fun setPasswordManager(provider: ServiceProviderInfo?) {
        val context = getApplication<Application>()
        launchWrite { mode ->
            val result = CredentialRepository.setPasswordManager(provider, mode)
            val msg = if (provider == null) {
                context.getString(R.string.password_manager_cleared)
            } else {
                context.getString(R.string.password_manager_updated, provider.appName)
            }
            result to msg
        }
    }

    fun unifyToApp(candidate: UnifiedAppCandidate) {
        val context = getApplication<Application>()
        launchWrite { mode ->
            val result = CredentialRepository.unifyToApp(candidate, mode)
            val msg = when {
                candidate.supportsBoth -> context.getString(R.string.unified_both_success, candidate.appName)
                candidate.passkeyProvider != null -> context.getString(R.string.unified_passkey_only, candidate.appName)
                else -> context.getString(R.string.unified_password_only, candidate.appName)
            }
            result to msg
        }
    }

    fun clearAll() {
        val context = getApplication<Application>()
        launchWrite { mode ->
            val result = CredentialRepository.clearAll(mode)
            result to context.getString(R.string.clear_all_success)
        }
    }

    fun toggleAccessibilityService(entry: AccessibilityServiceEntry, enabled: Boolean) {
        val context = getApplication<Application>()
        launchWrite { mode ->
            val result = CredentialRepository.setAccessibilityServiceEnabled(entry.provider, enabled, mode)
            val msg = if (enabled) {
                context.getString(R.string.accessibility_enabled_success, entry.provider.appName)
            } else {
                context.getString(R.string.accessibility_disabled_success, entry.provider.appName)
            }
            result to msg
        }
    }

    private fun launchWrite(action: suspend (PrivilegeMode) -> Pair<Result<Unit>, String>) {
        val context = getApplication<Application>()
        val mode = ThemePreferences.privilegeMode.value
        refreshJob?.cancel()
        viewModelScope.launch {
            writeMutex.withLock {
                refreshJob?.cancel()
                _uiState.update { it.copy(isLoading = true) }
                try {
                    val (result, successMsg) = action(mode)
                    handleWriteResult(result = result, successMsg = successMsg)
                } catch (ce: CancellationException) {
                    throw ce
                } catch (t: Throwable) {
                    AppLogger.log("SwitcherVM", "Write action threw exception: ${t.message}")
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            message = context.getString(R.string.operation_failed, t.localizedMessage ?: "")
                        )
                    }
                } finally {
                    _uiState.update { if (it.isLoading) it.copy(isLoading = false) else it }
                }
            }
        }
    }

    fun consumeMessage() {
        _uiState.update { it.copy(message = null) }
    }

    private suspend fun handleWriteResult(result: Result<Unit>, successMsg: String) {
        val context = getApplication<Application>()
        if (result.isSuccess) {
            val mode = ThemePreferences.privilegeMode.value
            val snapshot = CredentialRepository.readSnapshot(context, mode).getOrNull()
            _uiState.update {
                it.copy(
                    isLoading = false,
                    snapshot = snapshot ?: it.snapshot,
                    message = successMsg
                )
            }
        } else {
            val errMsg = result.exceptionOrNull()?.localizedMessage ?: ""
            _uiState.update {
                it.copy(
                    isLoading = false,
                    message = context.getString(R.string.operation_failed, errMsg)
                )
            }
        }
    }
}
