package org.openflux.app.ui.home

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import org.openflux.app.data.resolveQuickFields
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import mobile.Mobile
import org.openflux.app.LocalOpenFluxApp
import org.openflux.app.R
import org.openflux.app.data.BALANCER_PROFILE_ID
import org.openflux.app.data.ConnectionMode
import org.openflux.app.data.Profile
import org.openflux.app.data.ProfileBalancer
import org.openflux.app.data.ProfileRepository
import org.openflux.app.data.SettingsRepository
import org.openflux.app.data.transportLabel
import org.openflux.app.vpn.ConnectionHub
import org.openflux.app.vpn.ConnectionPhase
import org.openflux.app.vpn.ConnectionSnapshot
import org.openflux.app.vpn.SessionMode

private data class PinnedQuickFields(val loaded: Boolean, val keys: Set<String>?)

internal data class HomeState(
    val profiles: List<Profile> = emptyList(),
    val activeProfileId: String? = null,
) {
    val activeProfile: Profile? get() = profiles.find { it.id == activeProfileId }
}

class HomeViewModel(
    private val profileRepository: ProfileRepository,
    private val settingsRepository: SettingsRepository,
) : ViewModel() {
    internal val state: StateFlow<HomeState> = combine(
        profileRepository.observeAll(),
        settingsRepository.activeProfileId,
    ) { profiles, activeId -> HomeState(profiles, activeId) }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = HomeState(),
        )

    fun setActive(id: String) {
        viewModelScope.launch { settingsRepository.setActiveProfileId(id) }
    }

    fun saveProfile(profile: Profile) {
        viewModelScope.launch { profileRepository.save(profile) }
    }
}

@Composable
fun HomeScreen(
    onConnectRequested: (String) -> Unit,
    onDisconnectRequested: () -> Unit,
    onSocks5Requested: (String) -> Unit,
    onSocks5StopRequested: () -> Unit,
    onManageProfiles: () -> Unit,
) {
    val app = LocalOpenFluxApp.current
    val viewModel: HomeViewModel = viewModel(
        factory = viewModelFactory {
            initializer { HomeViewModel(app.profileRepository, app.settingsRepository) }
        },
    )

    val homeState by viewModel.state.collectAsState()
    val activeProfile = homeState.activeProfile
    val isBalancerSelected = homeState.activeProfileId == BALANCER_PROFILE_ID
    val connectionMode by app.settingsRepository.connectionMode.collectAsState(initial = ConnectionMode.VPN)
    val health by app.profileHealthStore.health.collectAsState()
    val lastConnectedProfileId by app.settingsRepository.lastConnectedProfileId.collectAsState(initial = null)
    val connection by ConnectionHub.state.collectAsState()
    val runningProfileId = connection.profileId ?: lastConnectedProfileId
    val runningProfile = remember(runningProfileId, homeState.profiles) {
        homeState.profiles.find { it.id == runningProfileId }
    }
    val connectTarget = remember(isBalancerSelected, health, homeState.profiles, homeState.activeProfileId, connection.phase) {
        if (isBalancerSelected && !connection.isActive) {
            ProfileBalancer.pick(homeState.profiles, health, app.profileHealthStore::isInCooldown)
        } else {
            activeProfile
        }
    }
    val balancerRunningProfile = remember(isBalancerSelected, runningProfile) {
        if (isBalancerSelected) runningProfile else null
    }
    val anyActive = connection.isActive && connection.phase != ConnectionPhase.Stopping
    val buttonState = when (connection.phase) {
        ConnectionPhase.Idle, ConnectionPhase.Error -> ConnectionButtonState.Idle
        ConnectionPhase.PermissionRequired -> ConnectionButtonState.PermissionRequired
        ConnectionPhase.Connecting -> ConnectionButtonState.Connecting
        ConnectionPhase.Establishing -> ConnectionButtonState.Establishing
        ConnectionPhase.Recovering -> ConnectionButtonState.Recovering
        ConnectionPhase.Stopping -> ConnectionButtonState.Stopping
        ConnectionPhase.Connected -> ConnectionButtonState.Connected
    }
    val socks5Port by app.settingsRepository.socks5Port.collectAsState(initial = 1080)
    val captchaUrl = connection.captchaDocUrl
    val captchaPending = connection.captchaPending
    val captchaDialogShowing = captchaUrl != null

    Column(
        modifier = Modifier.fillMaxSize().animateContentSize(),
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(Modifier.height(32.dp))
            ConnectionButton(
                state = buttonState,
                label = statusLabel(connection),
                enabled = when (connection.phase) {
                    ConnectionPhase.Stopping -> false
                    ConnectionPhase.Idle, ConnectionPhase.Error -> connectTarget != null
                    else -> true
                },
                onClick = {
                    val live = ConnectionHub.state.value
                    when {
                        live.phase == ConnectionPhase.Stopping -> Unit
                        live.isStoppable -> {
                            if (live.mode == SessionMode.SOCKS5) onSocks5StopRequested() else onDisconnectRequested()
                        }
                        connectionMode == ConnectionMode.SOCKS5 -> connectTarget?.let { onSocks5Requested(it.id) }
                        else -> connectTarget?.let { onConnectRequested(it.id) }
                    }
                },
            )

            if (captchaPending && !captchaDialogShowing) {
                TextButton(
                    onClick = { ConnectionHub.machine.reopenCaptchaPrompt() },
                    modifier = Modifier.padding(top = 4.dp),
                ) {
                    Text(stringResource(R.string.home_solve_check))
                }
            }

            Box(
                modifier = Modifier.height(24.dp),
                contentAlignment = Alignment.Center,
            ) {
                if (anyActive) {
                    TrafficLine(sent = connection.stats.bytesSent, received = connection.stats.bytesReceived)
                }
            }

            if (connection.mode == SessionMode.SOCKS5 && anyActive) {
                Socks5Hint(port = socks5Port)
            }

            val quickProfile = if (isBalancerSelected) null else activeProfile
            if (quickProfile != null && quickProfile.manualTransport == org.openflux.app.data.ManualTransport.OK) {
                OkPowerCard(
                    profile = quickProfile,
                    tunnelActive = anyActive,
                    onSave = viewModel::saveProfile,
                    modifier = Modifier.padding(vertical = 6.dp),
                )
            }
            if (quickProfile != null) {
                val pinnedState by remember(quickProfile.id) {
                    app.settingsRepository.pinnedQuickFields(quickProfile.id).map { PinnedQuickFields(true, it) }
                }.collectAsState(initial = PinnedQuickFields(false, null))
                if (pinnedState.loaded) {
                    QuickSettingsCard(
                        profile = quickProfile,
                        fields = quickProfile.resolveQuickFields(pinnedState.keys),
                        tunnelActive = anyActive,
                        onSave = viewModel::saveProfile,
                        modifier = Modifier.padding(vertical = 8.dp),
                    )
                }
            }
            Spacer(Modifier.height(16.dp))
        }

        var sheetOpen by remember { mutableStateOf(false) }
        Box(
            modifier = Modifier.fillMaxWidth(),
        ) {
            Button(
                onClick = {
                    if (homeState.profiles.isEmpty()) {
                        onManageProfiles()
                    } else {
                        sheetOpen = true
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp),
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                shape = RectangleShape,
            ) {
                Text(
                    text = when {
                        isBalancerSelected && connection.isActive && balancerRunningProfile != null ->
                            stringResource(R.string.balancer_profile_name) + " · " +
                                stringResource(R.string.balancer_connecting_via, balancerRunningProfile.name)
                        isBalancerSelected && connection.isActive ->
                            stringResource(R.string.balancer_profile_name) + " · " +
                                stringResource(R.string.balancer_no_target)
                        isBalancerSelected -> stringResource(R.string.balancer_profile_name)
                        connection.isActive && runningProfile != null -> runningProfile.name
                        activeProfile != null -> activeProfile.name
                        homeState.profiles.isEmpty() -> stringResource(R.string.profiles_add)
                        else -> stringResource(R.string.home_profile_selector_select)
                    },
                    maxLines = 1,
                    color = MaterialTheme.colorScheme.onSurface,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Icon(
                    imageVector = Icons.Filled.ArrowDropDown,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.size(20.dp),
                )
            }

            if (sheetOpen) {
                ProfilePickerSheet(
                    profiles = homeState.profiles,
                    activeProfileId = homeState.activeProfileId,
                    showBalancer = homeState.profiles.size > 1,
                    onSelect = { id ->
                        val live = ConnectionHub.state.value
                        val shouldStop = live.isStoppable &&
                            live.profileId != null &&
                            live.profileId != id
                        viewModel.setActive(id)
                        if (shouldStop) {
                            if (live.mode == SessionMode.SOCKS5) onSocks5StopRequested() else onDisconnectRequested()
                        }
                    },
                    onDismiss = { sheetOpen = false },
                )
            }
        }

        if (captchaUrl != null) {
CaptchaWebViewDialog(
            docUrl = captchaUrl,
            proxyHostPort = if (connection.mode == SessionMode.SOCKS5) "127.0.0.1:$socks5Port" else null,
                onDismiss = { ConnectionHub.machine.dismissCaptchaPrompt() },
                onSolved = { cookies, _ ->
                    if (runCatching { Mobile.provideCaptchaCookies(cookies) }.isSuccess) {
                        ConnectionHub.machine.captchaSolved()
                    }
                },
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ProfilePickerSheet(
    profiles: List<Profile>,
    activeProfileId: String?,
    showBalancer: Boolean,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    // pendingId reflects the tap immediately so the checkmark can animate before onSelect's dismiss tears the sheet down.
    var pendingId by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(),
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(bottom = 24.dp),
        ) {
            item {
                Text(
                    text = stringResource(R.string.home_profile_selector_select),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
                )
            }

            if (showBalancer) {
                item {
                    val balancerActive = (pendingId ?: activeProfileId) == BALANCER_PROFILE_ID
                    val balancerBackground by animateColorAsState(
                        targetValue = if (balancerActive) {
                            MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.5f)
                        } else {
                            MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.18f)
                        },
                        label = "balancerRowBackground",
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(balancerBackground)
                            .clickable {
                                if (activeProfileId == BALANCER_PROFILE_ID) {
                                    onDismiss()
                                    return@clickable
                                }
                                pendingId = BALANCER_PROFILE_ID
                                onSelect(BALANCER_PROFILE_ID)
                                scope.launch {
                                    delay(260)
                                    onDismiss()
                                }
                            }
                            .padding(horizontal = 12.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Shuffle,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.tertiary,
                        )
                        Column(modifier = Modifier.weight(1f).padding(start = 12.dp)) {
                            Text(
                                text = stringResource(R.string.balancer_profile_name),
                                color = MaterialTheme.colorScheme.tertiary,
                            )
                            Text(
                                text = stringResource(R.string.balancer_profile_hint),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        AnimatedVisibility(
                            visible = balancerActive,
                            enter = scaleIn() + fadeIn(),
                            exit = scaleOut() + fadeOut(),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Check,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.tertiary,
                            )
                        }
                    }
                }
                item {
                    HorizontalDivider(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp))
                }
            }

            items(profiles, key = { it.id }) { profile ->
                val active = profile.id == (pendingId ?: activeProfileId)
                val background by animateColorAsState(
                    targetValue = if (active) {
                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f)
                    } else {
                        MaterialTheme.colorScheme.surface.copy(alpha = 0f)
                    },
                    label = "profileRowBackground",
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(background)
                        .clickable {
                            if (profile.id == activeProfileId) {
                                onDismiss() // already active - nothing to animate, just close
                                return@clickable
                            }
                            pendingId = profile.id
                            // Commit immediately: onSelect runs on viewModelScope, which outlives this sheet.
                            onSelect(profile.id)
                            scope.launch {
                                delay(260)
                                onDismiss()
                            }
                        }
                        .padding(horizontal = 12.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(profile.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            text = stringResource(R.string.profile_transport_label) + ": " + transportLabel(profile.manualTransport),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        val badgeAlpha by animateFloatAsState(if (active) 1f else 0f, label = "profileBadgeAlpha")
                        Text(
                            text = stringResource(R.string.profiles_active_badge),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.alpha(badgeAlpha),
                        )
                    }
                    AnimatedVisibility(
                        visible = active,
                        enter = scaleIn() + fadeIn(),
                        exit = scaleOut() + fadeOut(),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Check,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun statusLabel(connection: ConnectionSnapshot): String {
    val captchaDialogShowing = connection.captchaDocUrl != null
    return when {
        connection.phase == ConnectionPhase.Idle -> stringResource(R.string.home_status_stopped)
        (connection.phase == ConnectionPhase.Connecting || connection.phase == ConnectionPhase.Establishing) &&
            connection.lastRetryDetail?.contains("balancer_url", ignoreCase = true) == true ->
            stringResource(R.string.home_status_wrong_editor_type)
        connection.phase == ConnectionPhase.Error ->
            stringResource(R.string.home_status_error, connection.error.orEmpty())
        connection.phase == ConnectionPhase.PermissionRequired ->
            stringResource(R.string.home_status_permission_required)
        connection.phase == ConnectionPhase.Stopping -> stringResource(R.string.home_status_stopping)
        connection.captchaPending && !captchaDialogShowing -> stringResource(R.string.home_status_captcha_pending)
        connection.captchaPending -> stringResource(R.string.home_status_captcha_open)
        connection.phase == ConnectionPhase.Connecting -> stringResource(R.string.home_status_connecting)
        connection.phase == ConnectionPhase.Establishing -> stringResource(R.string.home_status_connecting_channel)
        connection.phase == ConnectionPhase.Recovering -> stringResource(R.string.home_status_recovering)
        connection.phase == ConnectionPhase.Connected && connection.connectivityOk == false ->
            stringResource(R.string.home_status_one_way)
        connection.phase == ConnectionPhase.Connected -> stringResource(R.string.home_status_connected)
        else -> ""
    }
}

private fun formatBytes(bytes: Long): String {
    val units = listOf("B", "KB", "MB", "GB", "TB")
    var value = bytes.toDouble()
    var unitIndex = 0
    while (value >= 1024 && unitIndex < units.lastIndex) {
        value /= 1024
        unitIndex++
    }
    return "%.1f %s".format(value, units[unitIndex])
}

// Deliberately not styled like the primary ConnectionButton: this is the alternative path, not the default one.
@Composable
private fun Socks5Hint(port: Int) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Spacer(Modifier.height(16.dp))
        Text(
            text = stringResource(R.string.home_socks5_running, "127.0.0.1:$port"),
            style = MaterialTheme.typography.bodyMedium,
        )
        Text(
            text = stringResource(R.string.home_socks5_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 32.dp, vertical = 4.dp),
        )
    }
}

// Deliberately not a Card, so it reads as part of the status text rather than its own surface.
@Composable
private fun TrafficLine(sent: Long, received: Long, modifier: Modifier = Modifier) {
    val arrowTint = MaterialTheme.colorScheme.onSurfaceVariant
    Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically) {
        Icon(
            painter = painterResource(R.drawable.ic_arrow_up),
            contentDescription = "sent",
            tint = arrowTint,
            modifier = Modifier.size(18.dp),
        )
        Spacer(Modifier.width(4.dp))
        Text(
            text = formatBytes(sent),
            style = MaterialTheme.typography.bodyMedium,
            color = arrowTint,
        )
        Spacer(Modifier.width(16.dp))
        Icon(
            painter = painterResource(R.drawable.ic_arrow_down),
            contentDescription = "received",
            tint = arrowTint,
            modifier = Modifier.size(18.dp),
        )
        Spacer(Modifier.width(4.dp))
        Text(
            text = formatBytes(received),
            style = MaterialTheme.typography.bodyMedium,
            color = arrowTint,
        )
    }
}
