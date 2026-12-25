package org.openflux.app.ui.deploy

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import kotlinx.coroutines.launch
import org.openflux.app.LocalOpenFluxApp
import org.openflux.app.R
import org.openflux.app.data.DeployProblem
import org.openflux.app.data.DeployServer
import org.openflux.app.data.DeployServerRepository
import org.openflux.app.data.DeployStatus
import org.openflux.app.data.SshAuthMethod
import org.openflux.app.data.TlsMode
import org.openflux.app.deploy.DeployManager
import org.openflux.app.ui.SettingsDivider
import org.openflux.app.ui.SettingsSection
import org.openflux.app.ui.SettingsSwitchRow

private val FIELD_GAP = 12.dp
private val hostPattern = Regex("^[A-Za-z0-9.:\\-\\[\\]]+$")
private val domainPattern = Regex("^(?=.{1,253}$)([A-Za-z0-9](?:[A-Za-z0-9-]{0,61}[A-Za-z0-9])?\\.)+[A-Za-z]{2,}$")
private val emailPattern = Regex("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$")

class DeployServerEditViewModel(private val repository: DeployServerRepository) : ViewModel() {
    var busy by mutableStateOf(false)
        private set

    fun loadOrNew(id: String?, onLoaded: (DeployServer) -> Unit) {
        viewModelScope.launch {
            onLoaded(id?.let { repository.getById(it) } ?: DeployServer())
        }
    }

    fun save(server: DeployServer, deployAfter: Boolean, onSaved: (DeployServer) -> Unit) {
        if (busy) return
        busy = true
        viewModelScope.launch {
            try {
                val saved = repository.save(server.copy(name = server.name.ifBlank { server.host.trim() }))
                if (deployAfter) DeployManager.deploy(repository, saved)
                onSaved(saved)
            } finally {
                busy = false
            }
        }
    }

    fun delete(id: String, onDone: () -> Unit) {
        viewModelScope.launch {
            repository.delete(id)
            onDone()
        }
    }
}

internal fun deployFieldErrors(server: DeployServer): Map<DeployProblem, Int> {
    val errors = linkedMapOf<DeployProblem, Int>()
    val host = server.host.trim()
    when {
        host.isEmpty() -> errors[DeployProblem.HOST] = R.string.deploy_error_host_empty
        host.contains("://") || host.contains('/') -> errors[DeployProblem.HOST] = R.string.deploy_error_host_scheme
        !hostPattern.matches(host) -> errors[DeployProblem.HOST] = R.string.deploy_error_host_invalid
    }
    if (server.port !in 1..65535) errors[DeployProblem.PORT] = R.string.deploy_problem_port
    if (server.username.isBlank()) errors[DeployProblem.USERNAME] = R.string.deploy_problem_username
    if (server.authMethod == SshAuthMethod.PASSWORD && server.sshPassword.isEmpty()) {
        errors[DeployProblem.PASSWORD] = R.string.deploy_problem_password
    }
    if (server.authMethod == SshAuthMethod.KEY) {
        val pem = server.sshPrivateKeyPem.trim()
        when {
            pem.isEmpty() -> errors[DeployProblem.KEY] = R.string.deploy_problem_key
            !pem.startsWith("-----BEGIN") -> errors[DeployProblem.KEY] = R.string.deploy_error_key_format
        }
    }
    if (server.tlsMode == TlsMode.DOMAIN) {
        val domain = server.domain.trim()
        when {
            domain.isEmpty() -> errors[DeployProblem.DOMAIN] = R.string.deploy_problem_domain
            !domainPattern.matches(domain) -> errors[DeployProblem.DOMAIN] = R.string.deploy_error_domain_format
        }
        val email = server.email.trim()
        when {
            email.isEmpty() -> errors[DeployProblem.EMAIL] = R.string.deploy_problem_email
            !emailPattern.matches(email) -> errors[DeployProblem.EMAIL] = R.string.deploy_error_email_format
        }
    }
    if (server.repoUrl.isBlank()) errors[DeployProblem.REPO] = R.string.deploy_problem_repo
    if (server.registerNode && server.nodeName.isBlank()) errors[DeployProblem.NODE_NAME] = R.string.deploy_problem_node_name
    return errors
}

private val advancedProblems = setOf(DeployProblem.PORT, DeployProblem.REPO, DeployProblem.NODE_NAME)

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun DeployServerEditScreen(
    serverId: String?,
    onDone: () -> Unit,
    onDeployStarted: (String) -> Unit = { onDone() },
) {
    val app = LocalOpenFluxApp.current
    val viewModel: DeployServerEditViewModel = viewModel(
        factory = viewModelFactory { initializer { DeployServerEditViewModel(app.deployServerRepository) } },
    )

    var server by remember { mutableStateOf<DeployServer?>(null) }
    var showErrors by rememberSaveable { mutableStateOf(false) }
    var advancedOpen by rememberSaveable { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var secretVisible by remember { mutableStateOf(false) }
    LaunchedEffect(serverId) { viewModel.loadOrNew(serverId) { server = it } }
    val current = server ?: return

    val liveStatus by DeployManager.status.collectAsState()
    val errors = deployFieldErrors(current)
    fun errorFor(problem: DeployProblem): Int? = if (showErrors) errors[problem] else null

    fun submit(deploy: Boolean) {
        if (errors.isNotEmpty()) {
            showErrors = true
            if (errors.keys.any { it in advancedProblems }) advancedOpen = true
            return
        }
        viewModel.save(current, deploy) { saved ->
            if (deploy) onDeployStarted(saved.id) else onDone()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        stringResource(
                            if (serverId == null) R.string.deploy_edit_new_title else R.string.deploy_edit_title,
                        ),
                    )
                },
            )
        },
        bottomBar = {
            Surface(tonalElevation = 3.dp) {
                Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
                    AnimatedVisibility(visible = showErrors && errors.isNotEmpty()) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                Icons.Outlined.WarningAmber,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                stringResource(R.string.deploy_edit_fix_fields, errors.size),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        OutlinedButton(
                            onClick = { submit(deploy = false) },
                            enabled = !viewModel.busy,
                            modifier = Modifier.weight(1f),
                        ) {
                            Text(stringResource(R.string.deploy_edit_save))
                        }
                        Button(
                            onClick = { submit(deploy = true) },
                            enabled = !viewModel.busy && liveStatus[current.id] != DeployStatus.RUNNING,
                            modifier = Modifier.weight(1f),
                        ) {
                            if (viewModel.busy) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.onPrimary,
                                )
                            } else {
                                Text(stringResource(R.string.deploy_edit_save_and_deploy))
                            }
                        }
                    }
                }
            }
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            SettingsSection(title = stringResource(R.string.deploy_edit_server_section), icon = Icons.Outlined.Dns) {
                Column(modifier = Modifier.padding(16.dp)) {
                    FormField(
                        value = current.host,
                        onValueChange = { server = current.copy(host = it) },
                        label = stringResource(R.string.deploy_edit_host),
                        hint = stringResource(R.string.deploy_edit_host_hint),
                        error = errorFor(DeployProblem.HOST),
                        keyboardType = KeyboardType.Uri,
                    )
                    FormField(
                        value = current.username,
                        onValueChange = { server = current.copy(username = it) },
                        label = stringResource(R.string.deploy_edit_username),
                        hint = stringResource(R.string.deploy_edit_username_hint),
                        error = errorFor(DeployProblem.USERNAME),
                        modifier = Modifier.padding(top = FIELD_GAP),
                    )
                    FormField(
                        value = current.name,
                        onValueChange = { server = current.copy(name = it) },
                        label = stringResource(R.string.deploy_edit_name),
                        hint = stringResource(R.string.deploy_edit_name_hint),
                        modifier = Modifier.padding(top = FIELD_GAP),
                    )
                }
            }

            SettingsSection(title = stringResource(R.string.deploy_edit_auth_method), icon = Icons.Outlined.Key) {
                Column(modifier = Modifier.padding(16.dp)) {
                    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                        SegmentedButton(
                            selected = current.authMethod == SshAuthMethod.PASSWORD,
                            onClick = { server = current.copy(authMethod = SshAuthMethod.PASSWORD) },
                            shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
                        ) { Text(stringResource(R.string.deploy_edit_auth_password)) }
                        SegmentedButton(
                            selected = current.authMethod == SshAuthMethod.KEY,
                            onClick = { server = current.copy(authMethod = SshAuthMethod.KEY) },
                            shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
                        ) { Text(stringResource(R.string.deploy_edit_auth_key)) }
                    }
                    if (current.authMethod == SshAuthMethod.PASSWORD) {
                        FormField(
                            value = current.sshPassword,
                            onValueChange = { server = current.copy(sshPassword = it) },
                            label = stringResource(R.string.deploy_edit_password),
                            error = errorFor(DeployProblem.PASSWORD),
                            keyboardType = KeyboardType.Password,
                            secret = true,
                            secretVisible = secretVisible,
                            onToggleSecret = { secretVisible = !secretVisible },
                            modifier = Modifier.padding(top = FIELD_GAP),
                        )
                    } else {
                        OutlinedTextField(
                            value = current.sshPrivateKeyPem,
                            onValueChange = { server = current.copy(sshPrivateKeyPem = it) },
                            label = { Text(stringResource(R.string.deploy_edit_private_key)) },
                            placeholder = { Text("-----BEGIN OPENSSH PRIVATE KEY-----") },
                            isError = errorFor(DeployProblem.KEY) != null,
                            supportingText = errorFor(DeployProblem.KEY)?.let { res -> { Text(stringResource(res)) } },
                            minLines = 3,
                            maxLines = 6,
                            textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                            modifier = Modifier.fillMaxWidth().padding(top = FIELD_GAP),
                        )
                        FormField(
                            value = current.sshPassphrase,
                            onValueChange = { server = current.copy(sshPassphrase = it) },
                            label = stringResource(R.string.deploy_edit_passphrase),
                            keyboardType = KeyboardType.Password,
                            secret = true,
                            secretVisible = secretVisible,
                            onToggleSecret = { secretVisible = !secretVisible },
                            modifier = Modifier.padding(top = FIELD_GAP),
                        )
                    }
                }
            }

            SettingsSection(title = stringResource(R.string.deploy_edit_tls_mode), icon = Icons.Outlined.Lock) {
                Column(modifier = Modifier.padding(16.dp)) {
                    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                        val modes = listOf(
                            TlsMode.IP to R.string.deploy_edit_tls_ip,
                            TlsMode.DOMAIN to R.string.deploy_edit_tls_domain,
                            TlsMode.HTTP to R.string.deploy_edit_tls_http_short,
                        )
                        modes.forEachIndexed { index, (mode, label) ->
                            SegmentedButton(
                                selected = current.tlsMode == mode,
                                onClick = { server = current.copy(tlsMode = mode) },
                                shape = SegmentedButtonDefaults.itemShape(index = index, count = modes.size),
                            ) { Text(stringResource(label)) }
                        }
                    }
                    Text(
                        stringResource(
                            when (current.tlsMode) {
                                TlsMode.IP -> R.string.deploy_edit_tls_ip_hint
                                TlsMode.DOMAIN -> R.string.deploy_edit_port_hint_tls
                                TlsMode.HTTP -> R.string.deploy_edit_port_hint_http
                            },
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                    AnimatedVisibility(
                        visible = current.tlsMode == TlsMode.DOMAIN,
                        enter = expandVertically(tween(200)) + fadeIn(tween(200)),
                        exit = shrinkVertically(tween(160)) + fadeOut(tween(120)),
                    ) {
                        Column {
                            FormField(
                                value = current.domain,
                                onValueChange = { server = current.copy(domain = it) },
                                label = stringResource(R.string.deploy_edit_domain),
                                hint = stringResource(R.string.deploy_edit_domain_hint),
                                error = errorFor(DeployProblem.DOMAIN),
                                keyboardType = KeyboardType.Uri,
                                modifier = Modifier.padding(top = FIELD_GAP),
                            )
                            FormField(
                                value = current.email,
                                onValueChange = { server = current.copy(email = it) },
                                label = stringResource(R.string.deploy_edit_email),
                                error = errorFor(DeployProblem.EMAIL),
                                keyboardType = KeyboardType.Email,
                                modifier = Modifier.padding(top = FIELD_GAP),
                            )
                        }
                    }
                    AnimatedVisibility(
                        visible = current.tlsMode == TlsMode.HTTP,
                        enter = expandVertically(tween(200)) + fadeIn(tween(200)),
                        exit = shrinkVertically(tween(160)) + fadeOut(tween(120)),
                    ) {
                        Text(
                            stringResource(R.string.deploy_edit_tls_http_warning),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.padding(top = 8.dp),
                        )
                    }
                }
            }

            AdvancedSection(
                open = advancedOpen,
                onToggle = { advancedOpen = !advancedOpen },
            ) {
                Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                    FormField(
                        value = if (current.port == 0) "" else current.port.toString(),
                        onValueChange = { input -> server = current.copy(port = input.filter(Char::isDigit).take(5).toIntOrNull() ?: 0) },
                        label = stringResource(R.string.deploy_edit_port),
                        hint = stringResource(R.string.deploy_edit_port_hint),
                        error = errorFor(DeployProblem.PORT),
                        keyboardType = KeyboardType.Number,
                    )
                    if (current.knownHostKeyFingerprint.isNotBlank()) {
                        Text(
                            stringResource(R.string.deploy_edit_host_key_saved, current.knownHostKeyFingerprint),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 8.dp),
                        )
                        TextButton(onClick = { server = current.copy(knownHostKeyFingerprint = "") }) {
                            Text(stringResource(R.string.deploy_edit_forget_host_key))
                        }
                    }
                    FormField(
                        value = current.repoUrl,
                        onValueChange = { server = current.copy(repoUrl = it) },
                        label = stringResource(R.string.deploy_edit_repo_url),
                        error = errorFor(DeployProblem.REPO),
                        keyboardType = KeyboardType.Uri,
                        modifier = Modifier.padding(top = FIELD_GAP),
                    )
                    FormField(
                        value = current.gitRef,
                        onValueChange = { server = current.copy(gitRef = it) },
                        label = stringResource(R.string.deploy_edit_git_ref),
                        modifier = Modifier.padding(top = FIELD_GAP),
                    )
                }
                SettingsDivider()
                SettingsSwitchRow(
                    title = stringResource(R.string.deploy_edit_register_node),
                    summary = stringResource(R.string.deploy_edit_register_node_hint),
                    checked = current.registerNode,
                    onCheckedChange = { server = current.copy(registerNode = it) },
                )
                AnimatedVisibility(
                    visible = current.registerNode,
                    enter = expandVertically(tween(200)) + fadeIn(tween(200)),
                    exit = shrinkVertically(tween(160)) + fadeOut(tween(120)),
                ) {
                    Column {
                        Column(modifier = Modifier.padding(horizontal = 16.dp)) {
                            FormField(
                                value = current.nodeName,
                                onValueChange = { server = current.copy(nodeName = it) },
                                label = stringResource(R.string.deploy_edit_node_name),
                                error = errorFor(DeployProblem.NODE_NAME),
                            )
                            FormField(
                                value = current.nodeMaxKeys.toString(),
                                onValueChange = { input ->
                                    server = current.copy(nodeMaxKeys = input.filter(Char::isDigit).take(9).toIntOrNull() ?: 0)
                                },
                                label = stringResource(R.string.deploy_edit_node_max_keys),
                                keyboardType = KeyboardType.Number,
                                modifier = Modifier.padding(top = FIELD_GAP),
                            )
                        }
                        SettingsSwitchRow(
                            title = stringResource(R.string.deploy_edit_run_node_here),
                            summary = null,
                            checked = current.runNodeHere,
                            onCheckedChange = { server = current.copy(runNodeHere = it) },
                        )
                    }
                }
            }

            if (serverId != null) {
                TextButton(
                    onClick = { confirmDelete = true },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(stringResource(R.string.deploy_edit_delete), color = MaterialTheme.colorScheme.error)
                }
            }
        }
    }

    if (confirmDelete && serverId != null) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(stringResource(R.string.deploy_edit_delete_confirm_title)) },
            text = { Text(stringResource(R.string.deploy_edit_delete_confirm_text, current.name.ifBlank { current.host })) },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    viewModel.delete(serverId, onDone)
                }) {
                    Text(stringResource(R.string.deploy_edit_delete), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) {
                    Text(stringResource(R.string.deploy_edit_cancel))
                }
            },
        )
    }
}

@Composable
private fun AdvancedSection(open: Boolean, onToggle: () -> Unit, content: @Composable () -> Unit) {
    val rotation by animateFloatAsState(if (open) 180f else 0f, label = "deployAdvancedChevron")
    SettingsSection(title = stringResource(R.string.deploy_edit_advanced), icon = Icons.Outlined.Tune) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                stringResource(R.string.deploy_edit_advanced_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            IconButton(onClick = onToggle) {
                Icon(Icons.Filled.ExpandMore, contentDescription = null, modifier = Modifier.rotate(rotation))
            }
        }
        AnimatedVisibility(
            visible = open,
            enter = expandVertically(tween(200)) + fadeIn(tween(200)),
            exit = shrinkVertically(tween(160)) + fadeOut(tween(120)),
        ) {
            Column {
                SettingsDivider()
                content()
            }
        }
    }
}

@Composable
private fun FormField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    hint: String? = null,
    error: Int? = null,
    keyboardType: KeyboardType = KeyboardType.Text,
    secret: Boolean = false,
    secretVisible: Boolean = false,
    onToggleSecret: () -> Unit = {},
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        singleLine = true,
        isError = error != null,
        supportingText = when {
            error != null -> { { Text(stringResource(error)) } }
            hint != null -> { { Text(hint) } }
            else -> null
        },
        visualTransformation = if (secret && !secretVisible) PasswordVisualTransformation() else VisualTransformation.None,
        trailingIcon = if (secret) {
            {
                IconButton(onClick = onToggleSecret) {
                    Icon(
                        if (secretVisible) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                        contentDescription = stringResource(
                            if (secretVisible) R.string.deploy_edit_hide_secret else R.string.deploy_edit_show_secret,
                        ),
                    )
                }
            }
        } else {
            null
        },
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
        modifier = modifier.fillMaxWidth(),
    )
}
