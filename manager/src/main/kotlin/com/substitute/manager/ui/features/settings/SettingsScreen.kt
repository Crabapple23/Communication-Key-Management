package com.substitute.manager.ui.features.settings

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.ColorLens
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.NewReleases
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LargeTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.substitute.manager.BuildConfig
import com.substitute.manager.R
import com.substitute.manager.privilege.PrivilegeMode
import com.substitute.manager.ui.components.GroupedActionRow
import com.substitute.manager.ui.components.GroupedCard
import com.substitute.manager.ui.components.GroupedCardDivider
import com.substitute.manager.ui.components.SettingsSwitchCard
import com.substitute.manager.ui.components.SubstituteDialog
import com.substitute.manager.ui.components.SubstituteSegmentedSelector
import com.substitute.manager.ui.theme.AppShape
import com.substitute.manager.ui.theme.AppSpacing
import com.substitute.manager.ui.theme.ThemeMode
import com.substitute.manager.ui.theme.ThemePreferences
import com.substitute.manager.util.AppLogger
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    onPrivilegeModeChanged: () -> Unit
) {
    val context = LocalContext.current
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val currentTheme = ThemePreferences.themeMode.value
    val dynamicColor = ThemePreferences.dynamicColor.value
    val privilegeMode = ThemePreferences.privilegeMode.value

    var showLogDialog by remember { mutableStateOf(false) }
    var showAboutDialog by remember { mutableStateOf(false) }
    var logSnapshot by remember { mutableStateOf("") }

    val githubRepoUrl = "https://github.com/Crabapple23/Communication-Key-Management"
    val githubReleasesUrl = "$githubRepoUrl/releases"

    fun openUrl(url: String) {
        val opened = runCatching {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true
        }.getOrDefault(false)
        if (!opened) {
            Toast.makeText(context, context.getString(R.string.open_link_failed), Toast.LENGTH_SHORT).show()
        }
    }

    val exportLogLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/plain")
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.openOutputStream(uri)?.use { stream ->
                    stream.write(AppLogger.exportText().toByteArray(Charsets.UTF_8))
                } ?: error("Cannot open output stream")
            }.onSuccess {
                Toast.makeText(context, context.getString(R.string.log_export_success), Toast.LENGTH_SHORT).show()
            }.onFailure { err ->
                Toast.makeText(
                    context,
                    context.getString(R.string.log_export_failed, err.localizedMessage ?: ""),
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    fun copyLogsToClipboard() {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        clipboard?.setPrimaryClip(ClipData.newPlainText("Substitute Log", AppLogger.exportText()))
        Toast.makeText(context, context.getString(R.string.log_copied), Toast.LENGTH_SHORT).show()
    }

    fun launchExportLog() {
        val ts = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
        exportLogLauncher.launch("substitute-log-$ts.txt")
    }

    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            LargeTopAppBar(
                title = {
                    Text(
                        text = stringResource(R.string.nav_settings),
                        fontWeight = FontWeight.Bold
                    )
                },
                scrollBehavior = scrollBehavior
            )
        }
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
            item(key = "theme_mode") {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainer
                    ),
                    shape = AppShape.shapes.cardLarge
                ) {
                    Column(modifier = Modifier.padding(AppSpacing.cardPadding)) {
                        Text(
                            text = stringResource(R.string.theme_mode_title),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = stringResource(R.string.theme_mode_subtitle),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        SubstituteSegmentedSelector(
                            items = ThemeMode.entries,
                            selectedItem = currentTheme,
                            onItemSelected = { ThemePreferences.setThemeMode(it) },
                            itemLabel = { stringResource(ThemePreferences.getThemeModeLabelRes(it)) }
                        )
                    }
                }
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                item(key = "dynamic_color") {
                    SettingsSwitchCard(
                        icon = Icons.Rounded.ColorLens,
                        title = stringResource(R.string.dynamic_color_title),
                        subtitle = stringResource(R.string.dynamic_color_subtitle),
                        checked = dynamicColor,
                        onCheckedChange = { ThemePreferences.setDynamicColor(it) }
                    )
                }
            }

            item(key = "privilege_mode") {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainer
                    ),
                    shape = AppShape.shapes.cardLarge
                ) {
                    Column(modifier = Modifier.padding(AppSpacing.cardPadding)) {
                        Text(
                            text = stringResource(R.string.privilege_mode_title),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = stringResource(R.string.privilege_mode_subtitle),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        SubstituteSegmentedSelector(
                            items = PrivilegeMode.entries,
                            selectedItem = privilegeMode,
                            onItemSelected = {
                                ThemePreferences.setPrivilegeMode(it)
                                onPrivilegeModeChanged()
                            },
                            itemLabel = { stringResource(ThemePreferences.getPrivilegeModeLabelRes(it)) }
                        )
                    }
                }
            }

            item(key = "diagnostic_logs") {
                GroupedCard {
                    GroupedActionRow(
                        icon = Icons.Rounded.BugReport,
                        title = stringResource(R.string.log_view_title),
                        subtitle = stringResource(R.string.log_view_subtitle),
                        onClick = {
                            logSnapshot = AppLogger.exportText()
                            showLogDialog = true
                        }
                    )
                    GroupedCardDivider()
                    GroupedActionRow(
                        icon = Icons.Rounded.ContentCopy,
                        title = stringResource(R.string.log_copy_title),
                        subtitle = stringResource(R.string.log_copy_subtitle),
                        onClick = { copyLogsToClipboard() }
                    )
                    GroupedCardDivider()
                    GroupedActionRow(
                        icon = Icons.Rounded.Download,
                        title = stringResource(R.string.log_export_title),
                        subtitle = stringResource(R.string.log_export_subtitle),
                        onClick = { launchExportLog() }
                    )
                    GroupedCardDivider()
                    GroupedActionRow(
                        icon = Icons.Rounded.DeleteOutline,
                        title = stringResource(R.string.log_clear_title),
                        subtitle = stringResource(R.string.log_clear_subtitle),
                        onClick = {
                            AppLogger.clear()
                            Toast.makeText(context, context.getString(R.string.log_cleared), Toast.LENGTH_SHORT).show()
                        }
                    )
                }
            }

            item(key = "about") {
                GroupedCard {
                    GroupedActionRow(
                        icon = Icons.Rounded.Info,
                        title = stringResource(R.string.app_name),
                        subtitle = stringResource(
                            R.string.about_subtitle,
                            BuildConfig.VERSION_NAME,
                            BuildConfig.VERSION_CODE
                        ),
                        onClick = { showAboutDialog = true }
                    )
                    GroupedCardDivider()
                    GroupedActionRow(
                        icon = Icons.Rounded.Code,
                        title = stringResource(R.string.about_github_title),
                        subtitle = stringResource(R.string.about_github_subtitle),
                        onClick = { openUrl(githubRepoUrl) }
                    )
                    GroupedCardDivider()
                    GroupedActionRow(
                        icon = Icons.Rounded.NewReleases,
                        title = stringResource(R.string.about_releases_title),
                        subtitle = stringResource(R.string.about_releases_subtitle),
                        onClick = { openUrl(githubReleasesUrl) }
                    )
                }
            }
        }
    }

    if (showAboutDialog) {
        SubstituteDialog(
            onDismissRequest = { showAboutDialog = false },
            title = stringResource(R.string.about_dialog_title),
            confirmText = stringResource(R.string.about_open_github),
            dismissText = stringResource(R.string.close),
            onConfirm = {
                showAboutDialog = false
                openUrl(githubRepoUrl)
            }
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = stringResource(R.string.about_dialog_description),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = stringResource(
                        R.string.about_dialog_meta,
                        BuildConfig.VERSION_NAME,
                        BuildConfig.VERSION_CODE,
                        BuildConfig.APPLICATION_ID
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = stringResource(R.string.about_dialog_license),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }

    if (showLogDialog) {
        SubstituteDialog(
            onDismissRequest = { showLogDialog = false },
            title = stringResource(R.string.log_view_title),
            confirmText = stringResource(R.string.log_copy_action),
            dismissText = stringResource(R.string.close),
            onConfirm = {
                copyLogsToClipboard()
                showLogDialog = false
            }
        ) {
            Row(modifier = Modifier.fillMaxWidth()) {
                TextButton(onClick = { launchExportLog() }) {
                    Text(stringResource(R.string.log_export_action))
                }
                Spacer(modifier = Modifier.width(8.dp))
                TextButton(onClick = {
                    AppLogger.clear()
                    logSnapshot = AppLogger.exportText()
                }) {
                    Text(stringResource(R.string.log_clear_action))
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
            SelectionContainer {
                Text(
                    text = logSnapshot,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp,
                    lineHeight = 15.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}
