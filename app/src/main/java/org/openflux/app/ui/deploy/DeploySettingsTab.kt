package org.openflux.app.ui.deploy

import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.outlined.Autorenew
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.VpnKey
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.openflux.app.R
import org.openflux.app.ui.SettingsDivider
import org.openflux.app.ui.SettingsRow
import org.openflux.app.ui.SettingsSection
import org.openflux.app.ui.SettingsSwitchRow
import org.openflux.app.ui.StatusChip
import org.openflux.app.ui.StatusTone

@Composable
fun DeploySettingsTab(viewModel: DeployServerDetailViewModel) {
    val server by viewModel.server.collectAsState()
    val nodes by viewModel.nodes.collectAsState()
    val ingestTokens by viewModel.ingestTokens.collectAsState()
    var createTokenOpen by remember { mutableStateOf(false) }
    var ingestLabel by remember { mutableStateOf("") }
    var rotateConfirm by remember { mutableStateOf(false) }

    val node = server?.let { s -> nodes.firstOrNull { it.name == s.nodeName } }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        item {
            SettingsSection(title = stringResource(R.string.deploy_settings_node_section), icon = Icons.Outlined.Dns) {
                if (node == null) {
                    Column(Modifier.padding(16.dp)) {
                        Text(
                            stringResource(R.string.deploy_settings_node_missing),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        FilledTonalButton(
                            onClick = { server?.let { viewModel.createNode(it.nodeName, it.nodeMaxKeys) } },
                            modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                        ) { Text(stringResource(R.string.deploy_settings_register_node)) }
                    }
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                server?.nodeName.orEmpty().ifBlank { node.name },
                                style = MaterialTheme.typography.bodyLarge,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                stringResource(
                                    R.string.deploy_settings_node_heartbeat,
                                    formatTimestamp(node.lastHeartbeatAt)
                                        ?: stringResource(R.string.deploy_settings_node_never),
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        StatusChip(
                            text = nodeStatusLabel(node.status),
                            tone = if (node.status == "active") StatusTone.GOOD else StatusTone.WARNING,
                        )
                    }
                    SettingsDivider()
                    SettingsRow(title = stringResource(R.string.deploy_settings_node_max_keys, node.maxKeys))
                    SettingsDivider()
                    SettingsRow(
                        title = stringResource(R.string.deploy_settings_rotate_token),
                        summary = stringResource(R.string.deploy_settings_rotate_token_hint),
                        icon = Icons.Outlined.Autorenew,
                        onClick = { rotateConfirm = true },
                        showChevron = false,
                    )
                }
            }
        }

        item {
            SettingsSection(title = stringResource(R.string.deploy_settings_ingest_section), icon = Icons.Outlined.VpnKey) {
                Column(Modifier.padding(16.dp)) {
                    Text(
                        stringResource(R.string.deploy_settings_ingest_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    FilledTonalButton(
                        onClick = { createTokenOpen = true },
                        modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                    ) {
                        Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.deploy_settings_ingest_create))
                    }
                }
                SettingsDivider()
                if (ingestTokens.isEmpty()) {
                    Text(
                        stringResource(R.string.deploy_settings_ingest_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(16.dp),
                    )
                } else {
                    ingestTokens.forEachIndexed { index, token ->
                        if (index > 0) SettingsDivider()
                        SettingsSwitchRow(
                            title = token.label.ifBlank { stringResource(R.string.deploy_settings_token_no_label) },
                            summary = stringResource(
                                R.string.deploy_settings_ingest_created,
                                formatTimestamp(token.createdAt) ?: token.createdAt,
                            ),
                            checked = token.enabled,
                            onCheckedChange = { viewModel.setIngestTokenEnabled(token.id, it) },
                        )
                    }
                }
            }
        }
    }

    if (createTokenOpen) {
        AlertDialog(
            onDismissRequest = { createTokenOpen = false },
            title = { Text(stringResource(R.string.deploy_settings_ingest_create_title)) },
            text = {
                Column {
                    Text(
                        stringResource(R.string.deploy_settings_ingest_create_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedTextField(
                        value = ingestLabel,
                        onValueChange = { ingestLabel = it },
                        label = { Text(stringResource(R.string.deploy_settings_ingest_label)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.createIngestToken(ingestLabel.trim())
                        ingestLabel = ""
                        createTokenOpen = false
                    },
                    enabled = ingestLabel.isNotBlank(),
                ) { Text(stringResource(R.string.deploy_settings_ingest_create)) }
            },
            dismissButton = {
                TextButton(onClick = { createTokenOpen = false }) {
                    Text(stringResource(R.string.deploy_edit_cancel))
                }
            },
        )
    }

    val rotateTarget = node
    if (rotateConfirm && rotateTarget != null) {
        AlertDialog(
            onDismissRequest = { rotateConfirm = false },
            title = { Text(stringResource(R.string.deploy_settings_rotate_confirm_title)) },
            text = { Text(stringResource(R.string.deploy_settings_rotate_confirm_text)) },
            confirmButton = {
                TextButton(onClick = {
                    rotateConfirm = false
                    viewModel.rotateNodeToken(rotateTarget.id)
                }) {
                    Text(stringResource(R.string.deploy_settings_rotate_token), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { rotateConfirm = false }) {
                    Text(stringResource(R.string.deploy_edit_cancel))
                }
            },
        )
    }
}

@Composable
private fun nodeStatusLabel(status: String): String = when (status) {
    "active" -> stringResource(R.string.deploy_settings_node_status_active)
    "disabled" -> stringResource(R.string.deploy_settings_node_status_disabled)
    else -> status
}
