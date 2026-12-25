package org.openflux.app.ui.deploy

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.text.format.DateUtils
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.automirrored.outlined.Article
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.Replay
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.ui.platform.LocalContext
import org.openflux.app.data.TlsMode
import org.openflux.app.ui.StatusChip
import org.openflux.app.ui.StatusTone

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.openflux.app.LocalOpenFluxApp
import org.openflux.app.R
import org.openflux.app.data.DeployServer
import org.openflux.app.data.DeployServerRepository
import org.openflux.app.data.DeployStatus
import org.openflux.app.deploy.DeployManager

internal data class DeployListState(
    val servers: List<DeployServer> = emptyList(),
    val liveStatus: Map<String, DeployStatus> = emptyMap(),
    val currentStep: Map<String, String> = emptyMap(),
    val selectedIds: Set<String> = emptySet(),
    val batchRunning: Boolean = false,
) {
    fun statusFor(server: DeployServer): DeployStatus = liveStatus[server.id] ?: server.lastDeployStatus
}

class DeployListViewModel(private val repository: DeployServerRepository) : ViewModel() {
    private val selectedIds = MutableStateFlow<Set<String>>(emptySet())

    internal val state: StateFlow<DeployListState> = combine(
        repository.observeAll(),
        DeployManager.status,
        DeployManager.currentStep,
        selectedIds,
        DeployManager.batchRunning,
    ) { servers, liveStatus, currentStep, selected, batchRunning ->
        DeployListState(servers, liveStatus, currentStep, selected, batchRunning)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), DeployListState())

    fun toggleSelected(id: String) {
        selectedIds.update { if (id in it) it - id else it + id }
    }

    fun clearSelection() {
        selectedIds.value = emptySet()
    }

    fun deploySelected() {
        val servers = state.value.servers.filter { it.id in state.value.selectedIds }
        DeployManager.deployAll(repository, servers)
        clearSelection()
    }

    fun deploy(server: DeployServer) {
        DeployManager.deploy(repository, server)
    }

    fun delete(id: String) {
        viewModelScope.launch { repository.delete(id) }
    }
}

@Composable
fun DeployListScreen(onAddServer: () -> Unit, onOpenServer: (String) -> Unit) {
    val app = LocalOpenFluxApp.current
    val viewModel: DeployListViewModel = viewModel(
        factory = viewModelFactory { initializer { DeployListViewModel(app.deployServerRepository) } },
    )
    val state by viewModel.state.collectAsState()
    val context = LocalContext.current

    Scaffold(
        floatingActionButton = {
            FloatingActionButton(onClick = onAddServer) {
                Icon(Icons.Filled.Add, contentDescription = stringResource(R.string.deploy_add_server))
            }
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            AnimatedVisibility(
                visible = state.selectedIds.isNotEmpty(),
                enter = expandVertically(tween(220)) + fadeIn(tween(220)),
                exit = shrinkVertically(tween(180)) + fadeOut(tween(140)),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        stringResource(R.string.deploy_selected_count, state.selectedIds.size),
                        modifier = Modifier.weight(1f),
                    )
                    Button(onClick = viewModel::deploySelected, enabled = !state.batchRunning) {
                        Text(stringResource(R.string.deploy_deploy_selected))
                    }
                }
            }
            AnimatedVisibility(
                visible = state.batchRunning,
                enter = expandVertically(tween(220)) + fadeIn(tween(220)),
                exit = shrinkVertically(tween(180)) + fadeOut(tween(140)),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CircularProgressIndicator(modifier = Modifier.padding(end = 8.dp).size(20.dp), strokeWidth = 2.dp)
                    Text(stringResource(R.string.deploy_batch_running, state.selectedIds.size))
                }
            }

            if (state.servers.isEmpty()) {
                DeployEmptyState(onAddServer = onAddServer, modifier = Modifier.weight(1f))
            } else {
                LazyColumn(
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(top = 4.dp, bottom = 88.dp),
                ) {
                    items(state.servers, key = { it.id }) { server ->
                        DeployServerRow(
                            server = server,
                            status = state.statusFor(server),
                            currentStep = state.currentStep[server.id],
                            selected = server.id in state.selectedIds,
                            onClick = { onOpenServer(server.id) },
                            onToggleSelected = { viewModel.toggleSelected(server.id) },
                            onDeployNow = { viewModel.deploy(server) },
                            onOpenPanel = { openUrl(context, server.baseUrl + "/admin/") },
                            modifier = Modifier.animateItem(),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DeployEmptyState(onAddServer: () -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.fillMaxWidth().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Surface(
            shape = CircleShape,
            color = MaterialTheme.colorScheme.secondaryContainer,
            modifier = Modifier.size(72.dp),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    Icons.Outlined.Dns,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.size(36.dp),
                )
            }
        }
        Text(
            stringResource(R.string.deploy_empty_title),
            style = MaterialTheme.typography.titleMedium,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 16.dp),
        )
        Text(
            stringResource(R.string.deploy_empty_text),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 8.dp),
        )
        FilledTonalButton(onClick = onAddServer, modifier = Modifier.padding(top = 20.dp)) {
            Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.deploy_add_server))
        }
    }
}

@Composable
private fun DeployServerRow(
    server: DeployServer,
    status: DeployStatus,
    currentStep: String?,
    selected: Boolean,
    onClick: () -> Unit,
    onToggleSelected: () -> Unit,
    onDeployNow: () -> Unit,
    onOpenPanel: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val nodeMissing = status == DeployStatus.SUCCESS && server.nodeTokenMissing
    val tone = when {
        nodeMissing -> StatusTone.WARNING
        else -> when (status) {
            DeployStatus.NONE -> StatusTone.NEUTRAL
            DeployStatus.RUNNING -> StatusTone.BUSY
            DeployStatus.SUCCESS -> StatusTone.GOOD
            DeployStatus.FAILED -> StatusTone.ERROR
        }
    }
    val chipText = if (nodeMissing) stringResource(R.string.deploy_node_missing_short) else statusLabel(status)
    val lastDeploy = if (server.lastDeployAt > 0 && status != DeployStatus.RUNNING) {
        DateUtils.getRelativeTimeSpanString(
            server.lastDeployAt,
            System.currentTimeMillis(),
            DateUtils.MINUTE_IN_MILLIS,
        ).toString()
    } else {
        null
    }

    Card(
        modifier = modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
        onClick = onClick,
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(
            containerColor = if (selected) {
                MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.6f)
            } else {
                MaterialTheme.colorScheme.surfaceContainerLow
            },
        ),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 4.dp, end = 12.dp, top = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Checkbox(checked = selected, onCheckedChange = { onToggleSelected() })
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    server.name.ifBlank { server.host },
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    "${server.username}@${server.host}",
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            StatusChip(text = chipText, tone = tone)
        }
        if (status == DeployStatus.RUNNING) {
            Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                Text(
                    currentStep ?: stringResource(R.string.deploy_status_running),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 6.dp),
                )
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                lastDeploy?.let { stringResource(R.string.deploy_last_deploy, it) } ?: "",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            IconButton(onClick = onClick) {
                Icon(
                    Icons.AutoMirrored.Outlined.Article,
                    contentDescription = stringResource(R.string.deploy_action_logs),
                    modifier = Modifier.size(20.dp),
                )
            }
            if (status == DeployStatus.SUCCESS && server.tlsMode != TlsMode.HTTP) {
                IconButton(onClick = onOpenPanel) {
                    Icon(
                        Icons.AutoMirrored.Outlined.OpenInNew,
                        contentDescription = stringResource(R.string.deploy_action_open_panel),
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
            if (status != DeployStatus.RUNNING) {
                IconButton(onClick = onDeployNow) {
                    Icon(
                        if (status == DeployStatus.NONE) Icons.Filled.PlayArrow else Icons.Outlined.Replay,
                        contentDescription = stringResource(
                            if (status == DeployStatus.NONE) R.string.deploy_detail_deploy_now else R.string.deploy_action_retry,
                        ),
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }
    }
}

private fun openUrl(context: Context, url: String) {
    runCatching {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}

@Composable
internal fun statusLabel(status: DeployStatus): String = when (status) {
    DeployStatus.NONE -> stringResource(R.string.deploy_status_none)
    DeployStatus.RUNNING -> stringResource(R.string.deploy_status_running)
    DeployStatus.SUCCESS -> stringResource(R.string.deploy_status_success)
    DeployStatus.FAILED -> stringResource(R.string.deploy_status_failed)
}

@Composable
internal fun statusColor(status: DeployStatus): Color = when (status) {
    DeployStatus.NONE -> MaterialTheme.colorScheme.onSurfaceVariant
    DeployStatus.RUNNING -> MaterialTheme.colorScheme.primary
    DeployStatus.SUCCESS -> DeploySuccessGreen
    DeployStatus.FAILED -> MaterialTheme.colorScheme.error
}

internal fun statusIcon(status: DeployStatus) = when (status) {
    DeployStatus.NONE -> Icons.Filled.RadioButtonUnchecked
    DeployStatus.RUNNING -> Icons.Filled.PlayArrow
    DeployStatus.SUCCESS -> Icons.Filled.CheckCircle
    DeployStatus.FAILED -> Icons.Filled.Error
}

private val DeploySuccessGreen = Color(0xFF10B981)
