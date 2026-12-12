@file:Suppress("FunctionNaming")

package com.danielealbano.androidremotecontrolmcp.ui.screens.settings

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.AdminPanelSettings
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.CellTower
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LargeTopAppBar
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.danielealbano.androidremotecontrolmcp.R
import com.danielealbano.androidremotecontrolmcp.ui.components.TopBarTitle
import com.danielealbano.androidremotecontrolmcp.ui.navigation.SettingsRoute

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsIndexScreen(
    onNavigate: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.fillMaxSize()) {
        LargeTopAppBar(
            title = { TopBarTitle(stringResource(R.string.tab_settings)) },
            windowInsets = WindowInsets(0),
        )
        SettingsEntriesColumn(
            onNavigate = onNavigate,
            modifier =
                Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 12.dp, vertical = 8.dp),
        )
    }
}

private class SettingsIndexEntry(
    val icon: ImageVector,
    @StringRes val titleRes: Int,
    @StringRes val subtitleRes: Int,
    val route: String,
)

private val SETTINGS_INDEX_ENTRIES =
    listOf(
        SettingsIndexEntry(
            icon = Icons.Default.Language,
            titleRes = R.string.settings_language_title,
            subtitleRes = R.string.settings_language_subtitle,
            route = SettingsRoute.Language.route,
        ),
        SettingsIndexEntry(
            icon = Icons.Default.Tune,
            titleRes = R.string.settings_general_title,
            subtitleRes = R.string.settings_general_subtitle,
            route = SettingsRoute.General.route,
        ),
        SettingsIndexEntry(
            icon = Icons.Default.Key,
            titleRes = R.string.settings_access_title,
            subtitleRes = R.string.settings_access_subtitle,
            route = SettingsRoute.Access.route,
        ),
        SettingsIndexEntry(
            icon = Icons.Default.Lock,
            titleRes = R.string.settings_security_title,
            subtitleRes = R.string.settings_security_subtitle,
            route = SettingsRoute.Security.route,
        ),
        SettingsIndexEntry(
            icon = Icons.Default.Shield,
            titleRes = R.string.settings_privacy_title,
            subtitleRes = R.string.settings_privacy_subtitle,
            route = SettingsRoute.Privacy.route,
        ),
        SettingsIndexEntry(
            icon = Icons.Default.Cloud,
            titleRes = R.string.settings_tunnel_title,
            subtitleRes = R.string.settings_tunnel_subtitle,
            route = SettingsRoute.Tunnel.route,
        ),
        SettingsIndexEntry(
            icon = Icons.Default.Build,
            titleRes = R.string.settings_mcp_tools_title,
            subtitleRes = R.string.settings_mcp_tools_subtitle,
            route = SettingsRoute.McpTools.route,
        ),
        SettingsIndexEntry(
            icon = Icons.Default.Terminal,
            titleRes = R.string.settings_shell_title,
            subtitleRes = R.string.settings_shell_subtitle,
            route = SettingsRoute.Shell.route,
        ),
        SettingsIndexEntry(
            icon = Icons.Default.AdminPanelSettings,
            titleRes = R.string.settings_permissions_title,
            subtitleRes = R.string.settings_permissions_subtitle,
            route = SettingsRoute.Permissions.route,
        ),
        SettingsIndexEntry(
            icon = Icons.Default.Folder,
            titleRes = R.string.settings_storage_title,
            subtitleRes = R.string.settings_storage_subtitle,
            route = SettingsRoute.Storage.route,
        ),
        SettingsIndexEntry(
            icon = Icons.Default.CellTower,
            titleRes = R.string.event_channel_name,
            subtitleRes = R.string.event_channel_subtitle,
            route = SettingsRoute.ChannelSettings.route,
        ),
    )

@Composable
private fun SettingsEntriesColumn(
    onNavigate: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier) {
        SETTINGS_INDEX_ENTRIES.forEachIndexed { index, entry ->
            SettingsEntry(
                icon = entry.icon,
                title = stringResource(entry.titleRes),
                subtitle = stringResource(entry.subtitleRes),
                onClick = { onNavigate(entry.route) },
            )
            if (index < SETTINGS_INDEX_ENTRIES.lastIndex) {
                HorizontalDivider(
                    modifier = Modifier.padding(start = 68.dp, end = 12.dp),
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f),
                )
            }
        }
    }
}

@Composable
private fun SettingsEntry(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
) {
    ListItem(
        headlineContent = { Text(title) },
        supportingContent = { Text(subtitle) },
        leadingContent = {
            Box(
                modifier =
                    Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.secondaryContainer),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                )
            }
        },
        trailingContent = {
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null)
        },
        modifier =
            Modifier
                .clickable(
                    onClickLabel = stringResource(R.string.a11y_action_open),
                    onClick = onClick,
                ).padding(horizontal = 12.dp),
    )
}
