package org.openflux.app.ui.deploy

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.openflux.app.R
import org.openflux.app.data.AdminKey

private val keyTransports = listOf(
    "yandex" to R.string.profile_edit_transport_yandex,
    "volga" to R.string.profile_edit_transport_volga,
    "mailru" to R.string.profile_edit_transport_mailru,
    "boards" to R.string.profile_edit_transport_boards,
    "mts" to R.string.profile_edit_transport_mts,
    "telemost" to R.string.profile_edit_transport_telemost,
    "dion" to R.string.profile_edit_transport_dion,
    "ktalk" to R.string.profile_edit_transport_ktalk,
    "cupsonline" to R.string.profile_edit_transport_cups,
    "bitrix" to R.string.profile_edit_transport_bitrix,
    "pruffme" to R.string.profile_edit_transport_pruffme,
)

@Composable
fun DeployKeysTab(viewModel: DeployServerDetailViewModel) {
    val keys by viewModel.keys.collectAsState()
    var formOpen by remember { mutableStateOf(false) }
    var label by remember { mutableStateOf("") }
    var transport by remember { mutableStateOf("yandex") }
    var docUrl by remember { mutableStateOf("") }
    var trafficLimitGb by remember { mutableStateOf("") }
    var editing by remember { mutableStateOf<AdminKey?>(null) }
    var editLabel by remember { mutableStateOf("") }
    var editTransport by remember { mutableStateOf("yandex") }
    var editDocUrl by remember { mutableStateOf("") }
    var editLimitGb by remember { mutableStateOf("") }
    var editEnabled by remember { mutableStateOf(true) }
    var pendingDelete by remember { mutableStateOf<AdminKey?>(null) }
    var pendingRotate by remember { mutableStateOf<AdminKey?>(null) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            FilledTonalButton(
                onClick = { formOpen = !formOpen },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(
                    if (formOpen) Icons.Filled.Close else Icons.Filled.Add,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text(stringResource(if (formOpen) R.string.deploy_keys_close else R.string.deploy_keys_new_header))
            }
        }

        item {
            AnimatedVisibility(
                visible = formOpen,
                enter = expandVertically(tween(200)) + fadeIn(tween(200)),
                exit = shrinkVertically(tween(160)) + fadeOut(tween(120)),
            ) {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.large,
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                ) {
                    Column(Modifier.padding(16.dp)) {
                        KeyForm(
                            label = label,
                            onLabelChange = { label = it },
                            transport = transport,
                            onTransportChange = { transport = it },
                            docUrl = docUrl,
                            onDocUrlChange = { docUrl = it },
                            limitGb = trafficLimitGb,
                            onLimitChange = { trafficLimitGb = it },
                        )
                        Button(
                            onClick = {
                                viewModel.createKey(label, docUrl, trafficLimitGb.toDoubleOrNull(), "", transport)
                                label = ""
                                transport = "yandex"
                                docUrl = ""
                                trafficLimitGb = ""
                                formOpen = false
                            },
                            enabled = docUrl.isNotBlank(),
                            modifier = Modifier.fillMaxWidth().padding(top = 16.dp),
                        ) { Text(stringResource(R.string.deploy_keys_create)) }
                    }
                }
            }
        }

        item {
            Text(
                stringResource(R.string.deploy_keys_section) + if (keys.isNotEmpty()) " · ${keys.size}" else "",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(start = 4.dp, top = 8.dp),
            )
        }

        if (keys.isEmpty()) {
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.large,
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                ) {
                    Text(
                        stringResource(R.string.deploy_keys_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(16.dp),
                    )
                }
            }
        }

        items(keys, key = { it.id }) { key ->
            Column(Modifier.animateItem(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                KeyRow(
                    key = key,
                    onToggleEnabled = { viewModel.setKeyEnabled(key.id, !key.enabled) },
                    onRotateToken = { pendingRotate = key },
                    onEdit = {
                        if (editing?.id == key.id) {
                            editing = null
                        } else {
                            editing = key
                            editLabel = key.label
                            editTransport = key.transport
                            editDocUrl = key.docUrl
                            editLimitGb = if (key.trafficLimitBytes != null) {
                                "%.1f".format(key.trafficLimitBytes.toDouble() / 1024 / 1024 / 1024)
                            } else {
                                ""
                            }
                            editEnabled = key.enabled
                        }
                    },
                    onDelete = { pendingDelete = key },
                )
                AnimatedVisibility(
                    visible = editing?.id == key.id,
                    enter = expandVertically(tween(200)) + fadeIn(tween(200)),
                    exit = shrinkVertically(tween(160)) + fadeOut(tween(120)),
                ) {
                    val target = editing
                    if (target != null) {
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            shape = MaterialTheme.shapes.large,
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                        ) {
                            Column(Modifier.padding(16.dp)) {
                                Text(
                                    stringResource(R.string.deploy_keys_edit_title),
                                    style = MaterialTheme.typography.titleSmall,
                                )
                                KeyForm(
                                    label = editLabel,
                                    onLabelChange = { editLabel = it },
                                    transport = editTransport,
                                    onTransportChange = { editTransport = it },
                                    docUrl = editDocUrl,
                                    onDocUrlChange = { editDocUrl = it },
                                    limitGb = editLimitGb,
                                    onLimitChange = { editLimitGb = it },
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Text(stringResource(R.string.deploy_keys_edit_enabled))
                                    Switch(checked = editEnabled, onCheckedChange = { editEnabled = it })
                                }
                                Text(
                                    stringResource(R.string.deploy_keys_edit_hint),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(top = 8.dp),
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    OutlinedButton(onClick = { editing = null }, modifier = Modifier.weight(1f)) {
                                        Text(stringResource(R.string.deploy_keys_edit_cancel))
                                    }
                                    Button(
                                        onClick = {
                                            viewModel.updateKey(
                                                target.id,
                                                editLabel,
                                                editTransport,
                                                editDocUrl,
                                                editLimitGb.toDoubleOrNull(),
                                                editEnabled,
                                            )
                                            editing = null
                                        },
                                        modifier = Modifier.weight(1f),
                                    ) { Text(stringResource(R.string.deploy_keys_saved)) }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    pendingDelete?.let { key ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text(stringResource(R.string.deploy_keys_delete_confirm_title)) },
            text = { Text(stringResource(R.string.deploy_keys_delete_confirm_text, key.label.ifBlank { key.id.take(8) })) },
            confirmButton = {
                TextButton(onClick = {
                    pendingDelete = null
                    viewModel.deleteKey(key.id)
                }) {
                    Text(stringResource(R.string.deploy_keys_delete), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) {
                    Text(stringResource(R.string.deploy_keys_edit_cancel))
                }
            },
        )
    }

    pendingRotate?.let { key ->
        AlertDialog(
            onDismissRequest = { pendingRotate = null },
            title = { Text(stringResource(R.string.deploy_keys_rotate_confirm_title)) },
            text = { Text(stringResource(R.string.deploy_keys_rotate_confirm_text)) },
            confirmButton = {
                TextButton(onClick = {
                    pendingRotate = null
                    viewModel.rotateKeyToken(key.id)
                }) {
                    Text(stringResource(R.string.deploy_keys_rotate_token), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingRotate = null }) {
                    Text(stringResource(R.string.deploy_keys_edit_cancel))
                }
            },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun KeyForm(
    label: String,
    onLabelChange: (String) -> Unit,
    transport: String,
    onTransportChange: (String) -> Unit,
    docUrl: String,
    onDocUrlChange: (String) -> Unit,
    limitGb: String,
    onLimitChange: (String) -> Unit,
) {
    OutlinedTextField(
        value = label,
        onValueChange = onLabelChange,
        label = { Text(stringResource(R.string.deploy_keys_label)) },
        singleLine = true,
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
    )
    FlowRow(
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        keyTransports.forEach { (id, labelRes) ->
            FilterChip(
                selected = transport == id,
                onClick = { onTransportChange(id) },
                label = { Text(stringResource(labelRes)) },
            )
        }
    }
    OutlinedTextField(
        value = docUrl,
        onValueChange = onDocUrlChange,
        label = { Text(stringResource(docUrlLabelRes(transport))) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
    )
    OutlinedTextField(
        value = limitGb,
        onValueChange = onLimitChange,
        label = { Text(stringResource(R.string.deploy_keys_traffic_limit_gb)) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
    )
}

internal fun docUrlLabelRes(transport: String): Int = when (transport) {
    "mts" -> R.string.deploy_keys_doc_url_mts
    "telemost" -> R.string.deploy_keys_doc_url_telemost
    "dion" -> R.string.deploy_keys_doc_url_dion
    "ktalk" -> R.string.deploy_keys_doc_url_ktalk
    "cupsonline" -> R.string.deploy_keys_doc_url_cups
    "boards" -> R.string.deploy_keys_doc_url_boards
    "mailru" -> R.string.deploy_keys_doc_url_mailru
    "bitrix" -> R.string.deploy_keys_doc_url_bitrix
    "pruffme" -> R.string.deploy_keys_doc_url_pruffme
    else -> R.string.deploy_keys_doc_url_yandex
}

@Composable
private fun KeyRow(
    key: AdminKey,
    onToggleEnabled: () -> Unit,
    onRotateToken: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    var menuOpen by remember { mutableStateOf(false) }
    Card(
        modifier = Modifier.fillMaxWidth(),
        onClick = onEdit,
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    key.label.ifBlank { stringResource(R.string.deploy_keys_no_label) },
                    style = MaterialTheme.typography.bodyLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    key.transport + " · " + stringResource(
                        R.string.deploy_keys_used,
                        formatBytes(key.bytesSentTotal + key.bytesReceivedTotal),
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Switch(checked = key.enabled, onCheckedChange = { onToggleEnabled() })
            Box {
                IconButton(onClick = { menuOpen = true }) {
                    Icon(Icons.Filled.MoreVert, contentDescription = stringResource(R.string.deploy_keys_more))
                }
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.deploy_keys_edit)) },
                        leadingIcon = { Icon(Icons.Filled.Edit, contentDescription = null) },
                        onClick = {
                            menuOpen = false
                            onEdit()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.deploy_keys_rotate_token)) },
                        leadingIcon = { Icon(Icons.Filled.Refresh, contentDescription = null) },
                        onClick = {
                            menuOpen = false
                            onRotateToken()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.deploy_keys_delete), color = MaterialTheme.colorScheme.error) },
                        leadingIcon = {
                            Icon(Icons.Filled.Delete, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                        },
                        onClick = {
                            menuOpen = false
                            onDelete()
                        },
                    )
                }
            }
        }
    }
}
