package com.substitute.manager.ui.features.switcher

import android.content.Context
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccessibilityNew
import androidx.compose.material.icons.rounded.AdminPanelSettings
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.drawable.toBitmap
import com.substitute.manager.R
import com.substitute.manager.credential.AccessibilityServiceEntry
import com.substitute.manager.credential.CredentialRepository
import com.substitute.manager.credential.ServiceProviderInfo
import com.substitute.manager.credential.UnifiedAppCandidate
import com.substitute.manager.privilege.ActiveBackend
import com.substitute.manager.privilege.PrivilegeStatus
import com.substitute.manager.ui.components.GroupedActionRow
import com.substitute.manager.ui.components.GroupedCard
import com.substitute.manager.ui.components.GroupedCardDivider
import com.substitute.manager.ui.components.SubstituteDialog
import com.substitute.manager.ui.theme.AppShape
import com.substitute.manager.ui.theme.AppSpacing
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

private val appIconCache = ConcurrentHashMap<String, ImageBitmap>()

private suspend fun loadAppIconBitmap(context: Context, packageName: String): ImageBitmap? {
    appIconCache[packageName]?.let { return it }
    return withContext(Dispatchers.IO) {
        runCatching {
            val drawable = context.packageManager.getApplicationIcon(packageName)
            drawable.toBitmap(width = 96, height = 96).asImageBitmap().also {
                appIconCache[packageName] = it
            }
        }.getOrNull()
    }
}

@Composable
private fun AppPackageIcon(
    packageName: String?,
    fallbackIcon: ImageVector = Icons.Rounded.Apps
) {
    val context = LocalContext.current
    val bitmap by produceState<ImageBitmap?>(initialValue = packageName?.let { appIconCache[it] }, key1 = packageName) {
        value = if (packageName != null) loadAppIconBitmap(context, packageName) else null
    }

    if (bitmap != null) {
        Image(
            bitmap = bitmap!!,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .size(36.dp)
                .clip(AppShape.shapes.iconSmall)
        )
    } else {
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(AppShape.shapes.iconSmall)
                .background(MaterialTheme.colorScheme.surfaceContainerHighest),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = fallbackIcon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

private enum class ActiveDialog {
    NONE,
    PASSKEY_PICKER,
    PASSWORD_PICKER,
    ACCESSIBILITY_MANAGER,
    UNIFY_PICKER,
    CONFIRM_CLEAR_ALL
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SwitcherScreen(
    viewModel: SwitcherViewModel
) {
    val uiState by viewModel.uiState.collectAsState()
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()

    var activeDialog by remember { mutableStateOf(ActiveDialog.NONE) }

    LaunchedEffect(uiState.message) {
        val msg = uiState.message
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg)
            viewModel.consumeMessage()
        }
    }

    val isReady = uiState.privilegeStatus is PrivilegeStatus.Ready
    val passkeySubtitle = when {
        !uiState.snapshot.hasReadFromSystem -> stringResource(R.string.status_not_read)
        else -> uiState.snapshot.resolvePasskeyDisplay() ?: stringResource(R.string.status_none)
    }
    val passwordSubtitle = when {
        !uiState.snapshot.hasReadFromSystem -> stringResource(R.string.status_not_read)
        else -> uiState.snapshot.resolvePasswordDisplay() ?: stringResource(R.string.status_none)
    }
    val accessibilitySubtitle = when {
        !uiState.snapshot.hasReadFromSystem -> stringResource(R.string.status_not_read)
        uiState.snapshot.accessibilityEntries.isEmpty() -> stringResource(R.string.accessibility_none_installed)
        else -> {
            val enabledNames = uiState.snapshot.accessibilityEntries
                .filter { it.enabled }
                .map { it.provider.appName }
                .distinct()
            if (enabledNames.isEmpty()) {
                stringResource(R.string.accessibility_none_enabled)
            } else {
                stringResource(R.string.accessibility_enabled_list, enabledNames.joinToString("、"))
            }
        }
    }

    fun requirePrivilegeOrOpen(target: ActiveDialog) {
        when (uiState.privilegeStatus) {
            is PrivilegeStatus.Ready -> activeDialog = target
            is PrivilegeStatus.ShizukuPermissionRequired -> viewModel.requestShizukuPermission()
            is PrivilegeStatus.Unavailable -> viewModel.refresh(force = true)
        }
    }

    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            LargeTopAppBar(
                title = {
                    Text(
                        text = stringResource(R.string.app_name),
                        fontWeight = FontWeight.Bold
                    )
                },
                actions = {
                    if (uiState.isLoading) {
                        CircularProgressIndicator(
                            modifier = Modifier
                                .padding(end = 16.dp)
                                .size(22.dp),
                            strokeWidth = 2.5.dp
                        )
                    } else {
                        IconButton(onClick = { viewModel.refresh(force = true) }) {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = stringResource(R.string.refresh)
                            )
                        }
                    }
                },
                scrollBehavior = scrollBehavior
            )
        },
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(
                start = AppSpacing.screenHorizontalPadding,
                end = AppSpacing.screenHorizontalPadding,
                top = 8.dp,
                bottom = AppSpacing.screenBottomPadding
            ),
            verticalArrangement = Arrangement.spacedBy(AppSpacing.sectionSpacing)
        ) {
            item(key = "privilege_status") {
                PrivilegeStatusCard(
                    status = uiState.privilegeStatus,
                    onClick = {
                        when (uiState.privilegeStatus) {
                            is PrivilegeStatus.ShizukuPermissionRequired -> viewModel.requestShizukuPermission()
                            else -> viewModel.refresh(force = true)
                        }
                    }
                )
            }

            item(key = "providers_group") {
                GroupedCard {
                    GroupedActionRow(
                        icon = Icons.Rounded.Settings,
                        title = stringResource(R.string.passkey_provider_title),
                        subtitle = passkeySubtitle,
                        onClick = { requirePrivilegeOrOpen(ActiveDialog.PASSKEY_PICKER) }
                    )
                    GroupedCardDivider()
                    GroupedActionRow(
                        icon = Icons.Rounded.Settings,
                        title = stringResource(R.string.password_manager_title),
                        subtitle = passwordSubtitle,
                        onClick = { requirePrivilegeOrOpen(ActiveDialog.PASSWORD_PICKER) }
                    )
                    GroupedCardDivider()
                    GroupedActionRow(
                        icon = Icons.Rounded.AccessibilityNew,
                        title = stringResource(R.string.accessibility_compat_title),
                        subtitle = accessibilitySubtitle,
                        onClick = { requirePrivilegeOrOpen(ActiveDialog.ACCESSIBILITY_MANAGER) }
                    )
                }
            }

            item(key = "actions_group") {
                GroupedCard {
                    GroupedActionRow(
                        icon = Icons.Rounded.Link,
                        title = stringResource(R.string.unify_single_app_title),
                        subtitle = stringResource(R.string.unify_single_app_subtitle),
                        onClick = { requirePrivilegeOrOpen(ActiveDialog.UNIFY_PICKER) }
                    )
                    GroupedCardDivider()
                    GroupedActionRow(
                        icon = Icons.Rounded.DeleteSweep,
                        title = stringResource(R.string.clear_all_title),
                        subtitle = stringResource(R.string.clear_all_subtitle),
                        onClick = { requirePrivilegeOrOpen(ActiveDialog.CONFIRM_CLEAR_ALL) }
                    )
                    GroupedCardDivider()
                    GroupedActionRow(
                        icon = Icons.Rounded.Settings,
                        title = stringResource(R.string.open_system_settings_title),
                        subtitle = stringResource(R.string.open_system_settings_subtitle),
                        onClick = { CredentialRepository.openSystemCredentialSettings(context) }
                    )
                }
            }

            if (!isReady) {
                item(key = "privilege_tip") {
                    Text(
                        text = stringResource(R.string.privilege_footer_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 8.dp)
                    )
                }
            }
        }
    }

    when (activeDialog) {
        ActiveDialog.PASSKEY_PICKER -> {
            ProviderPickerDialog(
                title = stringResource(R.string.passkey_provider_title),
                providers = uiState.snapshot.passkeyProviders,
                currentFlatten = uiState.snapshot.currentPasskeyRaw?.split(":")?.firstOrNull()?.trim(),
                emptyHint = stringResource(R.string.no_passkey_providers_found),
                onDismiss = { activeDialog = ActiveDialog.NONE },
                onSelect = { selected ->
                    activeDialog = ActiveDialog.NONE
                    viewModel.setPasskeyProvider(selected)
                }
            )
        }

        ActiveDialog.PASSWORD_PICKER -> {
            ProviderPickerDialog(
                title = stringResource(R.string.password_manager_title),
                providers = uiState.snapshot.passwordProviders,
                currentFlatten = uiState.snapshot.currentPasswordRaw?.trim(),
                emptyHint = stringResource(R.string.no_password_managers_found),
                onDismiss = { activeDialog = ActiveDialog.NONE },
                onSelect = { selected ->
                    activeDialog = ActiveDialog.NONE
                    viewModel.setPasswordManager(selected)
                }
            )
        }

        ActiveDialog.ACCESSIBILITY_MANAGER -> {
            AccessibilityManagerDialog(
                entries = uiState.snapshot.accessibilityEntries,
                onDismiss = { activeDialog = ActiveDialog.NONE },
                onToggle = { entry, enabled ->
                    viewModel.toggleAccessibilityService(entry, enabled)
                },
                onOpenSystemAccessibility = {
                    CredentialRepository.openSystemAccessibilitySettings(context)
                }
            )
        }

        ActiveDialog.UNIFY_PICKER -> {
            val candidates = remember(uiState.snapshot) {
                uiState.snapshot.buildUnifiedCandidates()
            }
            UnifiedAppPickerDialog(
                candidates = candidates,
                onDismiss = { activeDialog = ActiveDialog.NONE },
                onSelect = { candidate ->
                    activeDialog = ActiveDialog.NONE
                    viewModel.unifyToApp(candidate)
                }
            )
        }

        ActiveDialog.CONFIRM_CLEAR_ALL -> {
            SubstituteDialog(
                onDismissRequest = { activeDialog = ActiveDialog.NONE },
                title = stringResource(R.string.clear_all_title),
                confirmText = stringResource(R.string.clear_confirm),
                onConfirm = {
                    activeDialog = ActiveDialog.NONE
                    viewModel.clearAll()
                }
            ) {
                Text(
                    text = stringResource(R.string.clear_all_confirm_message),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        ActiveDialog.NONE -> Unit
    }
}

@Composable
private fun PrivilegeStatusCard(
    status: PrivilegeStatus,
    onClick: () -> Unit
) {
    val icon = when (status) {
        is PrivilegeStatus.Ready -> Icons.Rounded.VerifiedUser
        is PrivilegeStatus.ShizukuPermissionRequired -> Icons.Rounded.Key
        is PrivilegeStatus.Unavailable -> Icons.Rounded.WarningAmber
    }
    val title = when (status) {
        is PrivilegeStatus.Ready -> when (status.backend) {
            ActiveBackend.SHIZUKU -> stringResource(R.string.privilege_ready_shizuku)
            ActiveBackend.ROOT -> stringResource(
                R.string.privilege_ready_root_with_provider,
                status.rootProvider?.displayName ?: "Root"
            )
        }
        is PrivilegeStatus.ShizukuPermissionRequired -> stringResource(R.string.privilege_request_shizuku_title)
        is PrivilegeStatus.Unavailable -> stringResource(R.string.privilege_unavailable_title)
    }
    val subtitle = when (status) {
        is PrivilegeStatus.Ready -> stringResource(R.string.privilege_ready_subtitle)
        is PrivilegeStatus.ShizukuPermissionRequired -> stringResource(R.string.privilege_request_shizuku_subtitle)
        is PrivilegeStatus.Unavailable -> stringResource(R.string.privilege_unavailable_subtitle)
    }
    val containerColor = when (status) {
        is PrivilegeStatus.Ready -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
        is PrivilegeStatus.ShizukuPermissionRequired -> MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f)
        is PrivilegeStatus.Unavailable -> MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.45f)
    }
    val iconBg = when (status) {
        is PrivilegeStatus.Ready -> MaterialTheme.colorScheme.primaryContainer
        is PrivilegeStatus.ShizukuPermissionRequired -> MaterialTheme.colorScheme.secondaryContainer
        is PrivilegeStatus.Unavailable -> MaterialTheme.colorScheme.errorContainer
    }
    val iconTint = when (status) {
        is PrivilegeStatus.Ready -> MaterialTheme.colorScheme.onPrimaryContainer
        is PrivilegeStatus.ShizukuPermissionRequired -> MaterialTheme.colorScheme.onSecondaryContainer
        is PrivilegeStatus.Unavailable -> MaterialTheme.colorScheme.onErrorContainer
    }

    GroupedCard(containerColor = containerColor) {
        GroupedActionRow(
            icon = icon,
            title = title,
            subtitle = subtitle,
            onClick = onClick,
            iconContainerColor = iconBg,
            iconColor = iconTint
        )
    }
}

@Composable
private fun ProviderPickerDialog(
    title: String,
    providers: List<ServiceProviderInfo>,
    currentFlatten: String?,
    emptyHint: String,
    onDismiss: () -> Unit,
    onSelect: (ServiceProviderInfo?) -> Unit
) {
    SubstituteDialog(
        onDismissRequest = onDismiss,
        title = title,
        dismissText = stringResource(R.string.close),
        onConfirm = null
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            SelectionRow(
                title = stringResource(R.string.status_none),
                subtitle = stringResource(R.string.option_none_subtitle),
                packageName = null,
                fallbackIcon = Icons.Rounded.Block,
                selected = currentFlatten.isNullOrBlank(),
                onClick = { onSelect(null) }
            )

            if (providers.isEmpty()) {
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = emptyHint,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                providers.forEach { provider ->
                    val isSelected = currentFlatten == provider.flatten ||
                        currentFlatten == provider.componentName.flattenToShortString()
                    SelectionRow(
                        title = provider.displayName,
                        subtitle = provider.packageName,
                        packageName = provider.packageName,
                        selected = isSelected,
                        onClick = { onSelect(provider) }
                    )
                }
            }
        }
    }
}

@Composable
private fun UnifiedAppPickerDialog(
    candidates: List<UnifiedAppCandidate>,
    onDismiss: () -> Unit,
    onSelect: (UnifiedAppCandidate) -> Unit
) {
    SubstituteDialog(
        onDismissRequest = onDismiss,
        title = stringResource(R.string.unify_single_app_title),
        dismissText = stringResource(R.string.close),
        onConfirm = null
    ) {
        if (candidates.isEmpty()) {
            Text(
                text = stringResource(R.string.no_unified_apps_found),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                candidates.forEach { candidate ->
                    val capability = when {
                        candidate.supportsBoth -> stringResource(R.string.capability_both)
                        candidate.passkeyProvider != null -> stringResource(R.string.capability_passkey_only)
                        else -> stringResource(R.string.capability_password_only)
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onSelect(candidate) }
                            .padding(vertical = 10.dp, horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        AppPackageIcon(
                            packageName = candidate.packageName,
                            fallbackIcon = Icons.Rounded.AdminPanelSettings
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = candidate.appName,
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.Medium
                            )
                            Text(
                                text = "$capability · ${candidate.packageName}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SelectionRow(
    title: String,
    subtitle: String,
    packageName: String?,
    selected: Boolean,
    onClick: () -> Unit,
    fallbackIcon: ImageVector = Icons.Rounded.Apps
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp, horizontal = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        AppPackageIcon(
            packageName = packageName,
            fallbackIcon = fallbackIcon
        )
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(modifier = Modifier.width(8.dp))
        RadioButton(
            selected = selected,
            onClick = onClick
        )
    }
}

@Composable
private fun AccessibilityManagerDialog(
    entries: List<AccessibilityServiceEntry>,
    onDismiss: () -> Unit,
    onToggle: (AccessibilityServiceEntry, Boolean) -> Unit,
    onOpenSystemAccessibility: () -> Unit
) {
    SubstituteDialog(
        onDismissRequest = onDismiss,
        title = stringResource(R.string.accessibility_compat_title),
        dismissText = stringResource(R.string.close),
        onConfirm = null
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (entries.isEmpty()) {
                Surface(
                    shape = AppShape.shapes.cardMedium,
                    color = MaterialTheme.colorScheme.surfaceContainerLow
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(AppShape.shapes.iconSmall)
                                .background(MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.AccessibilityNew,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.accessibility_empty_title),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = stringResource(R.string.accessibility_empty_hint),
                                style = MaterialTheme.typography.bodySmall,
                                lineHeight = 19.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    entries.forEach { entry ->
                        val rowContainer = if (entry.enabled) {
                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.28f)
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerLow
                        }
                        Surface(
                            shape = AppShape.shapes.cardMedium,
                            color = rowContainer
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onToggle(entry, !entry.enabled) }
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                AppPackageIcon(
                                    packageName = entry.provider.packageName,
                                    fallbackIcon = Icons.Rounded.AccessibilityNew
                                )
                                Spacer(modifier = Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = entry.provider.displayName,
                                        style = MaterialTheme.typography.bodyLarge,
                                        fontWeight = if (entry.enabled) FontWeight.Bold else FontWeight.Medium
                                    )
                                    Text(
                                        text = entry.provider.packageName,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Spacer(modifier = Modifier.width(8.dp))
                                Switch(
                                    checked = entry.enabled,
                                    onCheckedChange = { checked -> onToggle(entry, checked) }
                                )
                            }
                        }
                    }
                }
            }

            Surface(
                shape = AppShape.shapes.cardMedium,
                color = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.55f)
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Rounded.Info,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = stringResource(R.string.accessibility_limitations_title),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = stringResource(R.string.accessibility_limitations_body),
                        style = MaterialTheme.typography.bodySmall,
                        lineHeight = 19.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            TextButton(
                onClick = onOpenSystemAccessibility,
                modifier = Modifier.align(Alignment.End)
            ) {
                Text(stringResource(R.string.accessibility_open_system_settings))
            }
        }
    }
}
