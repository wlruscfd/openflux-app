package org.openflux.app.ui.deploy

import android.text.format.DateUtils
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.outlined.VpnKey
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.openflux.app.LocalOpenFluxApp
import org.openflux.app.OpenFluxApplication
import org.openflux.app.R
import org.openflux.app.data.AdminIngestToken
import org.openflux.app.data.AdminKey
import org.openflux.app.data.AdminNode
import org.openflux.app.data.ControlPlaneAdminClient
import org.openflux.app.data.DeployServer
import org.openflux.app.data.DeployServerRepository
import org.openflux.app.data.DeployStatus
import org.openflux.app.data.KeyToken
import org.openflux.app.data.StatsSummary
import org.openflux.app.data.TlsMode
import org.openflux.app.data.UsageDay
import org.openflux.app.deploy.DeployManager
import org.openflux.app.ui.StatusChip

data class DetailMessage(
    val text: String,
    val isError: Boolean,
    val secret: String? = null,
)

class DeployServerDetailViewModel(
    private val repository: DeployServerRepository,
    private val serverId: String,
    private val app: OpenFluxApplication,
) : ViewModel() {
    private val _server = MutableStateFlow<DeployServer?>(null)
    val server: StateFlow<DeployServer?> = _server

    private val _nodes = MutableStateFlow<List<AdminNode>>(emptyList())
    val nodes: StateFlow<List<AdminNode>> = _nodes

    private val _keys = MutableStateFlow<List<AdminKey>>(emptyList())
    val keys: StateFlow<List<AdminKey>> = _keys

    private val _ingestTokens = MutableStateFlow<List<AdminIngestToken>>(emptyList())
    val ingestTokens: StateFlow<List<AdminIngestToken>> = _ingestTokens

    private val _message = MutableStateFlow<DetailMessage?>(null)
    val message: StateFlow<DetailMessage?> = _message

    private val _issuedKeys = MutableStateFlow<List<KeyToken>>(emptyList())
    val issuedKeys: StateFlow<List<KeyToken>> = _issuedKeys

    private val _loading = MutableStateFlow(false)
    val loading: StateFlow<Boolean> = _loading

    private val _loadError = MutableStateFlow<String?>(null)
    val loadError: StateFlow<String?> = _loadError

    private val _usage = MutableStateFlow<List<UsageDay>>(emptyList())
    val usage: StateFlow<List<UsageDay>> = _usage

    private val _keyUsage = MutableStateFlow<List<UsageDay>>(emptyList())
    val keyUsage: StateFlow<List<UsageDay>> = _keyUsage

    private val _usageSummary = MutableStateFlow<StatsSummary?>(null)
    val usageSummary: StateFlow<StatsSummary?> = _usageSummary

    private val _usageError = MutableStateFlow<String?>(null)
    val usageError: StateFlow<String?> = _usageError

    private val _usageDays = MutableStateFlow(30)
    val usageDays: StateFlow<Int> = _usageDays

    private val _usageKeyId = MutableStateFlow<String?>(null)
    val usageKeyId: StateFlow<String?> = _usageKeyId

    private var adminClient: ControlPlaneAdminClient? = null

    fun load() {
        viewModelScope.launch {
            val s = repository.getById(serverId) ?: return@launch
            _server.value = s
            adminClient = ControlPlaneAdminClient(s.baseUrl, s.adminToken)
            refreshAll()
        }
    }

    fun deployNow() {
        val s = _server.value ?: return
        DeployManager.deploy(repository, s)
    }

    fun clearMessage() {
        _message.value = null
    }

    fun refreshAll() {
        viewModelScope.launch(Dispatchers.IO) {
            val client = adminClient ?: return@launch
            _loading.value = true
            val failures = mutableListOf<String>()
            runCatching { _nodes.value = client.listNodes() }
                .onFailure { failures.add(app.getString(R.string.deploy_nodes_load_failed, it.message.orEmpty())) }
            runCatching { _keys.value = client.listKeys() }
                .onFailure { failures.add(app.getString(R.string.deploy_keys_load_failed, it.message.orEmpty())) }
            runCatching { _ingestTokens.value = client.listIngestTokens() }
                .onFailure { failures.add(app.getString(R.string.deploy_tokens_load_failed, it.message.orEmpty())) }
            _loadError.value = failures.firstOrNull()
            _loading.value = false
        }
    }

    fun loadUsage(days: Int) {
        viewModelScope.launch(Dispatchers.IO) {
            val client = adminClient ?: return@launch
            runCatching {
                _usage.value = client.usageSummary(days)
                _keyUsage.value = client.keyUsage(_usageKeyId.value.orEmpty(), days)
                _usageSummary.value = client.statsSummary()
                _usageError.value = null
            }.onFailure {
                _usage.value = emptyList()
                _usageError.value = it.message ?: app.getString(R.string.deploy_generic_error)
            }
        }
    }

    fun selectUsageKey(id: String) {
        _usageKeyId.value = id
        loadUsage(_usageDays.value)
    }

    fun setUsageDays(days: Int) {
        _usageDays.value = days
        loadUsage(days)
    }

    fun createNode(name: String, maxKeys: Int) = runAction { client ->
        val created = client.createNode(name, maxKeys)
        _message.value = DetailMessage(
            text = app.getString(R.string.deploy_secret_node_title),
            isError = false,
            secret = created.token,
        )
        _nodes.value = client.listNodes()
    }

    fun rotateNodeToken(id: String) = runAction { client ->
        val token = client.rotateNodeToken(id)
        _message.value = DetailMessage(
            text = app.getString(R.string.deploy_secret_node_title),
            isError = false,
            secret = token,
        )
    }

    fun createKey(label: String, docUrl: String, trafficLimitGb: Double?, ownerRef: String, transport: String) = runAction { client ->
        val bytes = trafficLimitGb?.let { (it * 1024 * 1024 * 1024).toLong() }
        val created = client.createKey(label, docUrl, bytes, ownerRef, transport)
        _issuedKeys.update { it + created }
        _keys.value = client.listKeys()
    }

    fun setKeyEnabled(id: String, enabled: Boolean) = runAction { client ->
        client.setKeyEnabled(id, enabled)
        _keys.value = client.listKeys()
    }

    fun rotateKeyToken(id: String) = runAction { client ->
        val rotated = client.rotateKeyToken(id)
        _issuedKeys.update { it + rotated }
        _keys.value = client.listKeys()
    }

    fun dismissIssuedKey(key: KeyToken) {
        _issuedKeys.update { if (it.firstOrNull() == key) it.drop(1) else it }
    }

    fun deleteKey(id: String) = runAction { client ->
        client.deleteKey(id)
        _keys.value = client.listKeys()
    }

    fun updateKey(
        id: String,
        label: String,
        transport: String,
        docUrl: String,
        trafficLimitGb: Double?,
        enabled: Boolean,
    ) = runAction { client ->
        val bytes = trafficLimitGb?.let { (it * 1024 * 1024 * 1024).toLong() }
        client.patchKey(id, label, transport, docUrl, bytes, enabled)
        _message.value = DetailMessage(app.getString(R.string.deploy_keys_updated), isError = false)
        _keys.value = client.listKeys()
    }

    fun createIngestToken(label: String) = runAction { client ->
        val created = client.createIngestToken(label)
        _message.value = DetailMessage(
            text = app.getString(R.string.deploy_secret_ingest_title),
            isError = false,
            secret = created.token,
        )
        _ingestTokens.value = client.listIngestTokens()
    }

    fun setIngestTokenEnabled(id: String, enabled: Boolean) = runAction { client ->
        client.setIngestTokenEnabled(id, enabled)
        _ingestTokens.value = client.listIngestTokens()
    }

    private fun runAction(block: suspend (ControlPlaneAdminClient) -> Unit) {
        val client = adminClient ?: return
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { block(client) }
                .onFailure { _message.value = DetailMessage(it.message ?: app.getString(R.string.deploy_generic_error), isError = true) }
        }
    }
}

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun DeployServerDetailScreen(
    serverId: String,
    onEditServer: (String) -> Unit,
    onBack: () -> Unit,
) {
    val app = LocalOpenFluxApp.current
    val viewModel: DeployServerDetailViewModel = viewModel(
        factory = viewModelFactory {
            initializer { DeployServerDetailViewModel(app.deployServerRepository, serverId, app) }
        },
    )
    LaunchedEffect(serverId) { viewModel.load() }

    val server by viewModel.server.collectAsState()
    val liveStatus by DeployManager.status.collectAsState()
    val status = liveStatus[serverId] ?: server?.lastDeployStatus ?: DeployStatus.NONE
    val message by viewModel.message.collectAsState()
    val issuedKeys by viewModel.issuedKeys.collectAsState()
    val currentStepMap by DeployManager.currentStep.collectAsState()
    val currentStep = currentStepMap[serverId]
    val loading by viewModel.loading.collectAsState()
    val loadError by viewModel.loadError.collectAsState()

    var tabIndex by rememberSaveable { mutableIntStateOf(0) }
    var accessOpen by remember { mutableStateOf(false) }
    val tabs = listOf(
        R.string.deploy_detail_tab_log,
        R.string.deploy_detail_tab_keys,
        R.string.deploy_detail_tab_stats,
        R.string.deploy_detail_tab_settings,
    )

    LaunchedEffect(tabIndex) {
        if (tabIndex == 2) viewModel.loadUsage(viewModel.usageDays.value)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.deploy_back),
                        )
                    }
                },
                title = {
                    Column {
                        Text(
                            server?.name.orEmpty(),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        val s = server
                        if (s != null) {
                            Text(
                                "${s.username}@${s.host}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                },
                actions = {
                    IconButton(onClick = { accessOpen = true }, enabled = server != null) {
                        Icon(
                            Icons.Outlined.VpnKey,
                            contentDescription = stringResource(R.string.deploy_access_action),
                        )
                    }
                    IconButton(onClick = viewModel::refreshAll, enabled = !loading) {
                        Icon(
                            Icons.Filled.Refresh,
                            contentDescription = stringResource(R.string.deploy_refresh),
                        )
                    }
                    IconButton(onClick = { onEditServer(serverId) }) {
                        Icon(Icons.Filled.Edit, contentDescription = stringResource(R.string.deploy_edit_title))
                    }
                },
            )
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            DeployDetailHeader(
                server = server,
                status = status,
                currentStep = currentStep,
                loadError = loadError,
                onDeploy = viewModel::deployNow,
                onRefresh = viewModel::refreshAll,
            )

            val banner = message?.takeIf { it.secret == null }
            AnimatedVisibility(
                visible = banner != null,
                enter = expandVertically(tween(220)) + fadeIn(tween(220)),
                exit = shrinkVertically(tween(180)) + fadeOut(tween(140)),
            ) {
                val msg = banner
                if (msg != null) {
                    Card(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = if (msg.isError) {
                                MaterialTheme.colorScheme.errorContainer
                            } else {
                                MaterialTheme.colorScheme.primaryContainer
                            },
                        ),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(start = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                msg.text,
                                style = MaterialTheme.typography.bodySmall,
                                color = if (msg.isError) {
                                    MaterialTheme.colorScheme.onErrorContainer
                                } else {
                                    MaterialTheme.colorScheme.onPrimaryContainer
                                },
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            IconButton(onClick = viewModel::clearMessage) {
                                Icon(Icons.Filled.Close, contentDescription = null)
                            }
                        }
                    }
                }
            }

            TabRow(selectedTabIndex = tabIndex) {
                tabs.forEachIndexed { index, labelRes ->
                    Tab(
                        selected = tabIndex == index,
                        onClick = { tabIndex = index },
                        text = { Text(stringResource(labelRes)) },
                    )
                }
            }

            Box(Modifier.weight(1f)) {
                when (tabIndex) {
                    0 -> DeployLogTab(serverId)
                    1 -> DeployKeysTab(viewModel)
                    2 -> DeployUsageTab(viewModel)
                    else -> DeploySettingsTab(viewModel)
                }
            }
        }
    }

    issuedKeys.firstOrNull()?.let { key ->
        androidx.compose.runtime.key(key.token) {
            SecretDialog(
                title = stringResource(R.string.deploy_keys_issued),
                token = key.token,
                link = key.deepLink?.takeIf { it.isNotBlank() },
                onClose = { viewModel.dismissIssuedKey(key) },
            )
        }
    }

    val secretMessage = message?.takeIf { it.secret != null }
    if (secretMessage != null) {
        SecretDialog(
            title = secretMessage.text,
            token = secretMessage.secret.orEmpty(),
            onClose = viewModel::clearMessage,
        )
    }

    val s = server
    if (accessOpen && s != null) {
        val context = LocalContext.current
        ServerAccessDialog(
            server = s,
            canOpenPanel = status == DeployStatus.SUCCESS && s.tlsMode != TlsMode.HTTP,
            onOpenPanel = {
                runCatching {
                    context.startActivity(
                        android.content.Intent(
                            android.content.Intent.ACTION_VIEW,
                            android.net.Uri.parse(s.baseUrl + "/admin/"),
                        ),
                    )
                }
                accessOpen = false
            },
            onClose = { accessOpen = false },
        )
    }
}

@Composable
private fun DeployDetailHeader(
    server: DeployServer?,
    status: DeployStatus,
    currentStep: String?,
    loadError: String?,
    onDeploy: () -> Unit,
    onRefresh: () -> Unit,
) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            StatusChip(text = statusLabel(status), tone = deployStatusTone(status))
            Spacer(Modifier.width(10.dp))
            val lastDeploy = server?.takeIf { it.lastDeployAt > 0 && status != DeployStatus.RUNNING }?.let {
                stringResource(
                    R.string.deploy_last_deploy,
                    DateUtils.getRelativeTimeSpanString(
                        it.lastDeployAt,
                        System.currentTimeMillis(),
                        DateUtils.MINUTE_IN_MILLIS,
                    ).toString(),
                )
            }.orEmpty()
            Text(
                lastDeploy,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Button(onClick = onDeploy, enabled = status != DeployStatus.RUNNING) {
                if (status == DeployStatus.RUNNING) {
                    Text(stringResource(R.string.deploy_detail_deploying))
                } else {
                    Icon(
                        if (status == DeployStatus.NONE) Icons.Filled.PlayArrow else Icons.Filled.Replay,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        stringResource(
                            if (status == DeployStatus.NONE) R.string.deploy_detail_deploy_now else R.string.deploy_action_retry,
                        ),
                    )
                }
            }
        }
        if (status == DeployStatus.RUNNING) {
            LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 10.dp))
            Text(
                currentStep ?: stringResource(R.string.deploy_detail_deploying),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
        if (server?.nodeTokenMissing == true) {
            Text(
                stringResource(R.string.deploy_node_missing_banner),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(top = 8.dp),
            )
        }
        if (loadError != null) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    Icons.Filled.Error,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(16.dp),
                )
                Text(
                    loadError,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).padding(start = 6.dp),
                )
                TextButton(onClick = onRefresh) {
                    Text(stringResource(R.string.deploy_refresh))
                }
            }
        }
    }
}

@Composable
private fun DeployLogTab(serverId: String) {
    val logsMap by DeployManager.logs.collectAsState()
    val lines = logsMap[serverId].orEmpty()
    val listState = rememberLazyListState()
    val clipboardManager = LocalClipboardManager.current
    LaunchedEffect(lines.size) {
        val info = listState.layoutInfo
        val lastVisible = info.visibleItemsInfo.lastOrNull()?.index ?: -1
        val wasAtBottom = lastVisible >= info.totalItemsCount - 2
        if (lines.isNotEmpty() && wasAtBottom) listState.scrollToItem(lines.lastIndex)
    }
    if (lines.isEmpty()) {
        Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
            Text(
                stringResource(R.string.deploy_log_empty),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
        return
    }
    Column(Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.End,
        ) {
            TextButton(onClick = { clipboardManager.setText(AnnotatedString(lines.joinToString("\n"))) }) {
                Icon(Icons.Filled.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.logs_copy_all))
            }
        }
        SelectionContainer {
            LazyColumn(
                modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
                state = listState,
                contentPadding = PaddingValues(bottom = 16.dp),
            ) {
                items(lines) { line ->
                    Text(
                        line,
                        fontFamily = FontFamily.Monospace,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
    }
}
