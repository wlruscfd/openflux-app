package org.openflux.app.ui.settings

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings as AndroidSettings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Article
import androidx.compose.material.icons.automirrored.outlined.AltRoute
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.BatterySaver
import androidx.compose.material.icons.outlined.BugReport
import androidx.compose.material.icons.outlined.Clear
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.Extension
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.SettingsEthernet
import androidx.compose.material.icons.outlined.Update
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.content.getSystemService
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.openflux.app.LocalOpenFluxApp
import org.openflux.app.R
import org.openflux.app.data.ConnectionMode
import org.openflux.app.data.SettingsRepository
import org.openflux.app.data.SplitTunnelMode
import org.openflux.app.ui.SettingsDivider
import org.openflux.app.ui.SettingsRow
import org.openflux.app.ui.SettingsSection
import org.openflux.app.ui.SettingsSwitchRow
import org.openflux.app.ui.SettingsTextFieldRow
import org.openflux.app.ui.matchesQuery

private fun isIgnoringBatteryOptimizations(context: Context): Boolean {
    val powerManager = context.getSystemService<PowerManager>() ?: return true
    return powerManager.isIgnoringBatteryOptimizations(context.packageName)
}

private fun appVersion(context: Context): String =
    runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull().orEmpty()

private const val MTU_MIN = 576
private const val MTU_MAX = 9000
private const val PORT_MIN = 1024
private const val PORT_MAX = 65535

class SettingsViewModel(private val repository: SettingsRepository) : ViewModel() {
    val connectionMode = repository.connectionMode
    val defaultMtu = repository.defaultMtu
    val defaultDns = repository.defaultDns
    val socks5Port = repository.socks5Port
    val dynamicTransports = repository.dynamicTransports
    val transportsAutoUpdate = repository.transportsAutoUpdate
    val transportsChannel = repository.transportsChannel
    val splitTunnelMode = repository.splitTunnelMode
    val splitTunnelApps = repository.splitTunnelApps
    val splitTunnelSitesMode = repository.splitTunnelSitesMode
    val splitTunnelSites = repository.splitTunnelSites

    fun setConnectionMode(mode: ConnectionMode) = viewModelScope.launch { repository.setConnectionMode(mode) }
    fun setDefaultMtu(mtu: Int) = viewModelScope.launch { repository.setDefaultMtu(mtu) }
    fun setDefaultDns(dns: String) = viewModelScope.launch { repository.setDefaultDns(dns) }
    fun setSocks5Port(port: Int) = viewModelScope.launch { repository.setSocks5Port(port) }
    fun setDynamicTransports(enabled: Boolean) = viewModelScope.launch { repository.setDynamicTransports(enabled) }
    fun setTransportsAutoUpdate(enabled: Boolean) = viewModelScope.launch { repository.setTransportsAutoUpdate(enabled) }
}

private class SettingEntry(
    val title: String,
    val summary: String?,
    val content: @Composable () -> Unit,
)

private class SettingGroup(
    val title: String,
    val icon: ImageVector,
    val entries: List<SettingEntry>,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    onOpenSplitTunnel: () -> Unit,
    onOpenSiteSplitTunnel: () -> Unit,
    onOpenTransports: () -> Unit,
    onOpenLogs: () -> Unit = {},
) {
    val app = LocalOpenFluxApp.current
    val viewModel: SettingsViewModel = viewModel(
        factory = viewModelFactory { initializer { SettingsViewModel(app.settingsRepository) } },
    )

    val connectionMode by viewModel.connectionMode.collectAsState(initial = ConnectionMode.VPN)
    val dynamicTransports by viewModel.dynamicTransports.collectAsState(initial = true)
    val autoUpdate by viewModel.transportsAutoUpdate.collectAsState(initial = true)
    val channel by viewModel.transportsChannel.collectAsState(initial = "stable")
    val appsMode by viewModel.splitTunnelMode.collectAsState(initial = SplitTunnelMode.OFF)
    val apps by viewModel.splitTunnelApps.collectAsState(initial = emptySet())
    val sitesMode by viewModel.splitTunnelSitesMode.collectAsState(initial = SplitTunnelMode.OFF)
    val sites by viewModel.splitTunnelSites.collectAsState(initial = emptySet())

    var mtuText by remember { mutableStateOf<String?>(null) }
    var dnsText by remember { mutableStateOf<String?>(null) }
    var socks5PortText by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) {
        mtuText = viewModel.defaultMtu.first().toString()
        dnsText = viewModel.defaultDns.first()
        socks5PortText = viewModel.socks5Port.first().toString()
    }

    val context = LocalContext.current
    var batteryUnrestricted by remember { mutableStateOf(isIgnoringBatteryOptimizations(context)) }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                batteryUnrestricted = isIgnoringBatteryOptimizations(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    val version = remember { appVersion(context) }

    var query by rememberSaveable { mutableStateOf("") }

    val mtuError = stringResource(R.string.settings_error_mtu, MTU_MIN, MTU_MAX)
    val portError = stringResource(R.string.settings_error_port, PORT_MIN, PORT_MAX)
    val dnsError = stringResource(R.string.settings_error_dns)

    val connectionGroup = SettingGroup(
        title = stringResource(R.string.settings_section_connection),
        icon = Icons.Outlined.SettingsEthernet,
        entries = listOf(
            SettingEntry(
                title = stringResource(R.string.settings_connection_mode),
                summary = stringResource(
                    if (connectionMode == ConnectionMode.VPN) R.string.settings_connection_mode_vpn_hint
                    else R.string.settings_connection_mode_socks5_hint,
                ),
            ) {
                Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
                    Text(stringResource(R.string.settings_connection_mode), style = MaterialTheme.typography.bodyLarge)
                    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) {
                        SegmentedButton(
                            selected = connectionMode == ConnectionMode.VPN,
                            onClick = { viewModel.setConnectionMode(ConnectionMode.VPN) },
                            shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
                        ) { Text(stringResource(R.string.settings_connection_mode_vpn)) }
                        SegmentedButton(
                            selected = connectionMode == ConnectionMode.SOCKS5,
                            onClick = { viewModel.setConnectionMode(ConnectionMode.SOCKS5) },
                            shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
                        ) { Text(stringResource(R.string.settings_connection_mode_socks5)) }
                    }
                    Text(
                        stringResource(
                            if (connectionMode == ConnectionMode.VPN) R.string.settings_connection_mode_vpn_hint
                            else R.string.settings_connection_mode_socks5_hint,
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                }
            },
            SettingEntry(
                title = stringResource(R.string.settings_default_mtu),
                summary = stringResource(R.string.settings_default_mtu_summary),
            ) {
                mtuText?.let { text ->
                    val valid = text.toIntOrNull()?.let { it in MTU_MIN..MTU_MAX } == true
                    SettingsTextFieldRow(
                        title = stringResource(R.string.settings_default_mtu),
                        summary = stringResource(R.string.settings_default_mtu_summary),
                        value = text,
                        onValueChange = { input ->
                            mtuText = input
                            input.toIntOrNull()?.takeIf { it in MTU_MIN..MTU_MAX }?.let(viewModel::setDefaultMtu)
                        },
                        error = if (valid) null else mtuError,
                        keyboardType = KeyboardType.Number,
                    )
                }
            },
            SettingEntry(
                title = stringResource(R.string.settings_default_dns),
                summary = stringResource(R.string.settings_default_dns_summary),
            ) {
                dnsText?.let { text ->
                    SettingsTextFieldRow(
                        title = stringResource(R.string.settings_default_dns),
                        summary = stringResource(R.string.settings_default_dns_summary),
                        value = text,
                        onValueChange = { input ->
                            dnsText = input
                            if (input.isNotBlank()) viewModel.setDefaultDns(input.trim())
                        },
                        error = if (text.isBlank()) dnsError else null,
                        keyboardType = KeyboardType.Uri,
                        placeholder = "77.88.8.8",
                    )
                }
            },
            SettingEntry(
                title = stringResource(R.string.settings_socks5_port),
                summary = stringResource(R.string.settings_socks5_port_summary),
            ) {
                socks5PortText?.let { text ->
                    val valid = text.toIntOrNull()?.let { it in PORT_MIN..PORT_MAX } == true
                    SettingsTextFieldRow(
                        title = stringResource(R.string.settings_socks5_port),
                        summary = stringResource(R.string.settings_socks5_port_summary),
                        value = text,
                        onValueChange = { input ->
                            socks5PortText = input
                            input.toIntOrNull()?.takeIf { it in PORT_MIN..PORT_MAX }?.let(viewModel::setSocks5Port)
                        },
                        error = if (valid) null else portError,
                        keyboardType = KeyboardType.Number,
                    )
                }
            },
            SettingEntry(
                title = stringResource(R.string.settings_battery_title),
                summary = stringResource(
                    if (batteryUnrestricted) R.string.settings_battery_already_unrestricted
                    else R.string.settings_battery_summary,
                ),
            ) {
                SettingsRow(
                    title = stringResource(R.string.settings_battery_title),
                    summary = stringResource(
                        if (batteryUnrestricted) R.string.settings_battery_already_unrestricted
                        else R.string.settings_battery_summary,
                    ),
                    icon = Icons.Outlined.BatterySaver,
                    onClick = if (batteryUnrestricted) null else {
                        {
                            context.startActivity(
                                Intent(
                                    AndroidSettings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                                    Uri.parse("package:${context.packageName}"),
                                ),
                            )
                        }
                    },
                )
            },
        ),
    )

    val appsSummary = splitSummary(appsMode, apps.size, R.string.settings_split_tunnel_summary_off)
    val sitesSummary = splitSummary(sitesMode, sites.size, R.string.settings_site_split_tunnel_summary_off)
    val tunnelGroup = SettingGroup(
        title = stringResource(R.string.settings_section_tunnel),
        icon = Icons.AutoMirrored.Outlined.AltRoute,
        entries = listOf(
            SettingEntry(stringResource(R.string.settings_split_tunnel), appsSummary) {
                SettingsRow(
                    title = stringResource(R.string.settings_split_tunnel),
                    summary = appsSummary,
                    icon = Icons.Outlined.Apps,
                    onClick = onOpenSplitTunnel,
                )
            },
            SettingEntry(stringResource(R.string.settings_site_split_tunnel), sitesSummary) {
                SettingsRow(
                    title = stringResource(R.string.settings_site_split_tunnel),
                    summary = sitesSummary,
                    icon = Icons.Outlined.Language,
                    onClick = onOpenSiteSplitTunnel,
                )
            },
        ),
    )

    val transportsSummary = stringResource(R.string.settings_transports_manage_summary, channel)
    val transportsGroup = SettingGroup(
        title = stringResource(R.string.settings_section_transports),
        icon = Icons.Outlined.Extension,
        entries = listOf(
            SettingEntry(stringResource(R.string.transports_use_downloaded), stringResource(R.string.settings_dynamic_short)) {
                SettingsSwitchRow(
                    title = stringResource(R.string.transports_use_downloaded),
                    summary = stringResource(R.string.settings_dynamic_short),
                    checked = dynamicTransports,
                    onCheckedChange = { viewModel.setDynamicTransports(it) },
                    icon = Icons.Outlined.CloudDownload,
                )
            },
            SettingEntry(stringResource(R.string.transports_auto_update), stringResource(R.string.settings_auto_update_short)) {
                SettingsSwitchRow(
                    title = stringResource(R.string.transports_auto_update),
                    summary = stringResource(R.string.settings_auto_update_short),
                    checked = autoUpdate,
                    onCheckedChange = { viewModel.setTransportsAutoUpdate(it) },
                    icon = Icons.Outlined.Update,
                )
            },
            SettingEntry(stringResource(R.string.settings_js_transports), transportsSummary) {
                SettingsRow(
                    title = stringResource(R.string.settings_js_transports),
                    summary = transportsSummary,
                    icon = Icons.Outlined.Extension,
                    onClick = onOpenTransports,
                )
            },
        ),
    )

    val diagnosticsGroup = SettingGroup(
        title = stringResource(R.string.settings_section_diagnostics),
        icon = Icons.Outlined.BugReport,
        entries = listOf(
            SettingEntry(stringResource(R.string.settings_logs), stringResource(R.string.settings_logs_summary)) {
                SettingsRow(
                    title = stringResource(R.string.settings_logs),
                    summary = stringResource(R.string.settings_logs_summary),
                    icon = Icons.AutoMirrored.Outlined.Article,
                    onClick = onOpenLogs,
                )
            },
        ),
    )

    val aboutGroup = SettingGroup(
        title = stringResource(R.string.settings_section_about),
        icon = Icons.Outlined.Info,
        entries = listOf(
            SettingEntry(stringResource(R.string.settings_version), version) {
                SettingsRow(
                    title = stringResource(R.string.app_name),
                    summary = stringResource(R.string.settings_version_value, version),
                    icon = Icons.Outlined.Info,
                )
            },
        ),
    )

    val groups = listOf(connectionGroup, tunnelGroup, transportsGroup, diagnosticsGroup, aboutGroup)
    val visible = groups.mapNotNull { group ->
        val entries = if (matchesQuery(query, group.title)) {
            group.entries
        } else {
            group.entries.filter { matchesQuery(query, it.title, it.summary) }
        }
        if (entries.isEmpty()) null else SettingGroup(group.title, group.icon, entries)
    }

    Scaffold(topBar = { TopAppBar(title = { Text(stringResource(R.string.settings_title)) }) }) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                singleLine = true,
                placeholder = { Text(stringResource(R.string.settings_search)) },
                leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                trailingIcon = if (query.isNotEmpty()) {
                    {
                        IconButton(onClick = { query = "" }) {
                            Icon(Icons.Outlined.Clear, contentDescription = stringResource(R.string.settings_search_clear))
                        }
                    }
                } else {
                    null
                },
                shape = MaterialTheme.shapes.extraLarge,
                modifier = Modifier.fillMaxWidth(),
            )

            if (visible.isEmpty()) {
                Text(
                    stringResource(R.string.settings_search_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
            }

            visible.forEach { group ->
                SettingsSection(title = group.title, icon = group.icon) {
                    group.entries.forEachIndexed { index, entry ->
                        if (index > 0) SettingsDivider()
                        entry.content()
                    }
                }
            }
        }
    }
}

@Composable
private fun splitSummary(mode: SplitTunnelMode, count: Int, offRes: Int): String = when (mode) {
    SplitTunnelMode.OFF -> stringResource(offRes)
    SplitTunnelMode.EXCLUDE -> stringResource(R.string.settings_split_tunnel_summary, stringResource(R.string.split_tunnel_mode_exclude), count)
    SplitTunnelMode.INCLUDE -> stringResource(R.string.settings_split_tunnel_summary, stringResource(R.string.split_tunnel_mode_include), count)
}
