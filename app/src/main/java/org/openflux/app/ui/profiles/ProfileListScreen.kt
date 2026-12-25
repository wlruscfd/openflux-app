package org.openflux.app.ui.profiles

import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TextButton
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import org.openflux.app.LocalOpenFluxApp
import org.openflux.app.OpenFluxApplication
import org.openflux.app.R
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import org.openflux.app.data.Profile
import org.openflux.app.data.KeyResolver
import org.openflux.app.data.ProfileDeepLink
import org.openflux.app.data.parseTransportName
import org.openflux.app.data.ProfileRepository
import org.openflux.app.data.SettingsRepository
import org.openflux.app.vpn.OpenFluxSocks5Service
import org.openflux.app.vpn.OpenFluxVpnService
import org.openflux.app.vpn.TunnelStatus

internal data class ProfileListState(
    val profiles: List<Profile> = emptyList(),
    val activeProfileId: String? = null,
)

class ProfileListViewModel(
    private val profileRepository: ProfileRepository,
    private val settingsRepository: SettingsRepository,
) : ViewModel() {
    internal val state: StateFlow<ProfileListState> = combine(
        profileRepository.observeAll(),
        settingsRepository.activeProfileId,
    ) { profiles, activeId -> ProfileListState(profiles, activeId) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), ProfileListState())

    fun setActive(id: String) {
        viewModelScope.launch { settingsRepository.setActiveProfileId(id) }
    }

    fun delete(id: String) {
        viewModelScope.launch {
            profileRepository.delete(id)
            settingsRepository.clearPinnedQuickFields(id)
            if (state.value.activeProfileId == id) settingsRepository.setActiveProfileId(null)
        }
    }

    /** Saves an imported profile, filling in a document the key has not published yet. */
    fun saveImported(profile: Profile) {
        viewModelScope.launch {
            val saved = if (profile.docUrl.isBlank() && profile.docUrls.isEmpty()) {
                val resolved = KeyResolver().resolve(profile.controlUrl, profile.keyToken)
                if (resolved != null && (resolved.docUrl.isNotBlank() || resolved.docUrls.isNotEmpty())) {
                    profile.copy(
                        docUrl = resolved.docUrl,
                        docUrls = resolved.docUrls,
                        manualTransport = if (resolved.transportName.isNotBlank()) {
                            parseTransportName(resolved.transportName)
                        } else {
                            profile.manualTransport
                        },
                    )
                } else {
                    profile
                }
            } else {
                profile
            }
            profileRepository.save(saved)
        }
    }
}

@Composable
fun ProfileListScreen(
    onAddProfile: () -> Unit,
    onScanQr: () -> Unit,
    onEditProfile: (String) -> Unit,
) {
    val app = LocalOpenFluxApp.current
    val viewModel: ProfileListViewModel = viewModel(
        factory = viewModelFactory {
            initializer { ProfileListViewModel(app.profileRepository, app.settingsRepository) }
        },
    )
    val state by viewModel.state.collectAsState()
    val cookieRecords by app.cookiePushStore.records.collectAsState()
    val scope = androidx.compose.runtime.rememberCoroutineScope()

    val context = LocalContext.current
    val clipboardManager = LocalClipboardManager.current

    var fabExpanded by remember { mutableStateOf(false) }
    var shareMenuProfile by remember { mutableStateOf<Profile?>(null) }
    var qrProfile by remember { mutableStateOf<Profile?>(null) }
    val health by app.profileHealthStore.health.collectAsState()
    val vpnStatus by OpenFluxVpnService.callback.status.collectAsState()
    val socks5Status by OpenFluxSocks5Service.callback.status.collectAsState()
    val tunnelActive = vpnStatus is TunnelStatus.Connected || vpnStatus is TunnelStatus.Connecting ||
        socks5Status is TunnelStatus.Connected || socks5Status is TunnelStatus.Connecting
    var pinging by remember { mutableStateOf(false) }
    var pingProgress by remember { mutableStateOf("") }
    var pingStates by remember { mutableStateOf<Map<String, PingBadge>>(emptyMap()) }
    var banner by remember { mutableStateOf<String?>(null) }

    suspend fun pingAll(profiles: List<Profile>) {
        pinging = true
        pingStates = emptyMap()
        var failed = 0
        for ((i, p) in profiles.withIndex()) {
            pingProgress = app.getString(R.string.profiles_ping_progress, i + 1, profiles.size, p.name)
            pingStates = pingStates + (p.id to PingBadge(app.getString(R.string.profiles_ping_checking), busy = true))
            val result = org.openflux.app.data.ProfilePinger.ping(p, app)
            if (result.latencyMs != null) {
                app.profileHealthStore.recordPingSuccess(p.id, result.latencyMs)
                pingStates = pingStates + (p.id to PingBadge(formatLatency(app, result.latencyMs)))
            } else {
                failed++
                val human = result.error ?: app.getString(R.string.error_human_timeout)
                app.profileHealthStore.recordFailure(p.id, human)
                pingStates = pingStates + (p.id to PingBadge(human, failed = true))
            }
        }
        banner = if (failed > 0) app.getString(R.string.profiles_ping_failed_summary, failed, profiles.size) else null
        pinging = false
        pingProgress = ""
    }

    fun persistedPing(profileId: String): PingBadge? {
        val h = health[profileId] ?: return null
        return when {
            h.lastFailureAt > h.lastSuccessAt && h.lastFailureReason.isNotBlank() ->
                PingBadge(h.lastFailureReason, failed = true)
            h.latencyMs > 0 -> PingBadge(formatLatency(app, h.latencyMs))
            else -> null
        }
    }

    Scaffold(
        floatingActionButton = {
            AddProfileFabMenu(
                expanded = fabExpanded,
                onExpandedChange = { fabExpanded = it },
                onAddManually = onAddProfile,
                onAddFromClipboard = {
                    val clipboardText = clipboardManager.getText()?.text
                    val profile = clipboardText?.let { ProfileDeepLink.parse(Uri.parse(it)) }
                    if (profile != null) {
                        viewModel.saveImported(profile)
                        Toast.makeText(
                            context,
                            context.getString(R.string.profiles_clipboard_added),
                            Toast.LENGTH_SHORT,
                        ).show()
                    } else {
                        Toast.makeText(
                            context,
                            context.getString(R.string.profiles_clipboard_invalid),
                            Toast.LENGTH_SHORT,
                        ).show()
                    }
                },
                onScanQr = onScanQr,
            )
        },
    ) { padding ->
        // Transparent click-catcher: while the FAB menu is open, a tap on any free space collapses it.
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .clickable(enabled = fabExpanded) { fabExpanded = false },
        ) {
            if (state.profiles.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(stringResource(R.string.profiles_empty), textAlign = TextAlign.Center)
                }
            } else {
                Column(Modifier.fillMaxSize()) {
                    banner?.let { message ->
                        androidx.compose.material3.Card(
                            colors = androidx.compose.material3.CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.errorContainer,
                            ),
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(start = 14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    message,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                    modifier = Modifier.weight(1f),
                                )
                                androidx.compose.material3.IconButton(onClick = { banner = null }) {
                                    androidx.compose.material3.Icon(
                                        Icons.Filled.Close,
                                        contentDescription = null,
                                    )
                                }
                            }
                        }
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            when {
                                pinging -> pingProgress
                                tunnelActive -> stringResource(R.string.ping_stop_vpn)
                                else -> stringResource(R.string.profiles_ping_hint)
                            },
                            style = androidx.compose.material3.MaterialTheme.typography.bodySmall,
                            color = androidx.compose.material3.MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(
                            onClick = { scope.launch { pingAll(state.profiles) } },
                            enabled = !pinging && !tunnelActive,
                        ) {
                            Text(stringResource(R.string.profiles_ping_all))
                        }
                    }
                    LazyColumn(Modifier.fillMaxSize()) {
                        items(state.profiles, key = { it.id }) { profile ->
                            ProfileRow(
                                profile = profile,
                                active = profile.id == state.activeProfileId,
                                cookieRecord = cookieRecords[profile.id],
                                ping = pingStates[profile.id] ?: persistedPing(profile.id),
                                onSelect = { viewModel.setActive(profile.id) },
                                onEdit = { onEditProfile(profile.id) },
                                onShare = { shareMenuProfile = profile },
                                onDelete = { viewModel.delete(profile.id) },
                                modifier = Modifier.animateItem(),
                            )
                        }
                    }
                }
            }
        }
    }

    if (shareMenuProfile != null) {
        ProfileShareMenuDialog(
            onExportClipboard = {
                shareMenuProfile?.let { profile ->
                    clipboardManager.setText(AnnotatedString(ProfileDeepLink.buildUri(profile).toString()))
                    Toast.makeText(
                        context,
                        context.getString(R.string.profile_share_clipboard_copied),
                        Toast.LENGTH_SHORT,
                    ).show()
                }
                shareMenuProfile = null
            },
            onShowQr = {
                qrProfile = shareMenuProfile
                shareMenuProfile = null
            },
            onDismiss = { shareMenuProfile = null },
        )
    }
    qrProfile?.let { profile ->
        ShareProfileDialog(profile = profile, onDismiss = { qrProfile = null })
    }
}

private fun formatLatency(app: OpenFluxApplication, latencyMs: Long): String =
    if (latencyMs < 1000) {
        app.getString(R.string.ping_unit_ms, latencyMs)
    } else {
        app.getString(R.string.ping_unit_s, latencyMs / 1000.0)
    }