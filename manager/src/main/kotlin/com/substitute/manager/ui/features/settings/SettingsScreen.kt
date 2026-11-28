package com.substitute.manager.ui.features.settings

import android.os.Build
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ColorLens
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LargeTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.substitute.manager.BuildConfig
import com.substitute.manager.R
import com.substitute.manager.privilege.PrivilegeMode
import com.substitute.manager.ui.components.GroupedActionRow
import com.substitute.manager.ui.components.GroupedCard
import com.substitute.manager.ui.components.SettingsSwitchCard
import com.substitute.manager.ui.components.SubstituteSegmentedSelector
import com.substitute.manager.ui.theme.AppShape
import com.substitute.manager.ui.theme.AppSpacing
import com.substitute.manager.ui.theme.ThemeMode
import com.substitute.manager.ui.theme.ThemePreferences

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    onPrivilegeModeChanged: () -> Unit
) {
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val currentTheme = ThemePreferences.themeMode.value
    val dynamicColor = ThemePreferences.dynamicColor.value
    val privilegeMode = ThemePreferences.privilegeMode.value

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

            item(key = "about") {
                GroupedCard {
                    GroupedActionRow(
                        icon = Icons.Rounded.Info,
                        title = stringResource(R.string.app_name),
                        subtitle = stringResource(R.string.about_subtitle, BuildConfig.VERSION_NAME),
                        onClick = {},
                        enabled = false
                    )
                }
            }
        }
    }
}
