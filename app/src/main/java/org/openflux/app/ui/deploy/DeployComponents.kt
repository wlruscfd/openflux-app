package org.openflux.app.ui.deploy

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.os.PersistableBundle
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import java.time.OffsetDateTime
import java.time.format.DateTimeFormatter
import org.openflux.app.R
import org.openflux.app.data.DeployServer
import org.openflux.app.data.DeployStatus
import org.openflux.app.ui.StatusTone

private val timestampFormatter = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm")

internal fun formatTimestamp(raw: String?): String? {
    if (raw == null) return null
    return runCatching { OffsetDateTime.parse(raw).format(timestampFormatter) }.getOrDefault(raw)
}

internal fun formatBytes(bytes: Long): String {
    if (bytes <= 0) return "0 B"
    val units = arrayOf("B", "KB", "MB", "GB", "TB")
    var value = bytes.toDouble()
    var unit = 0
    while (value >= 1024 && unit < units.lastIndex) {
        value /= 1024
        unit++
    }
    return if (value >= 100 || unit == 0) {
        "${value.toInt()} ${units[unit]}"
    } else {
        String.format("%.1f %s", value, units[unit])
    }
}

internal fun deployStatusTone(status: DeployStatus): StatusTone = when (status) {
    DeployStatus.NONE -> StatusTone.NEUTRAL
    DeployStatus.RUNNING -> StatusTone.BUSY
    DeployStatus.SUCCESS -> StatusTone.GOOD
    DeployStatus.FAILED -> StatusTone.ERROR
}

internal fun copySensitive(context: Context, value: String, feedback: Int) {
    val clip = ClipData.newPlainText("OpenFlux", value)
    clip.description.extras = PersistableBundle().apply {
        putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true)
    }
    val result = runCatching {
        checkNotNull(context.getSystemService(ClipboardManager::class.java)).setPrimaryClip(clip)
    }
    Toast.makeText(
        context,
        if (result.isSuccess) feedback else R.string.deploy_keys_copy_failed,
        Toast.LENGTH_SHORT,
    ).show()
}

@Composable
internal fun SecretDialog(
    title: String,
    token: String,
    onClose: () -> Unit,
    link: String? = null,
) {
    val context = LocalContext.current
    AlertDialog(
        onDismissRequest = onClose,
        properties = DialogProperties(dismissOnClickOutside = false),
        title = { Text(title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    stringResource(R.string.deploy_secret_once_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (link != null) {
                    SecretValue(
                        label = stringResource(R.string.deploy_secret_link_label),
                        value = link,
                        modifier = Modifier.padding(top = 12.dp),
                    )
                }
                SecretValue(
                    label = stringResource(R.string.deploy_secret_token_label),
                    value = token,
                    modifier = Modifier.padding(top = 12.dp),
                )
            }
        },
        confirmButton = {
            Column(Modifier.fillMaxWidth()) {
                if (link != null) {
                    Button(
                        onClick = { copySensitive(context, link, R.string.profile_share_copied) },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text(stringResource(R.string.profile_share_copy)) }
                }
                TextButton(
                    onClick = { copySensitive(context, token, R.string.quick_field_copied) },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text(stringResource(R.string.deploy_keys_copy_token)) }
                TextButton(onClick = onClose, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.deploy_keys_close))
                }
            }
        },
    )
}

@Composable
private fun SecretValue(label: String, value: String, modifier: Modifier = Modifier) {
    Column(modifier) {
        Text(
            label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        SelectionContainer {
            Text(
                value,
                fontFamily = FontFamily.Monospace,
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

@Composable
internal fun ServerAccessDialog(
    server: DeployServer,
    canOpenPanel: Boolean,
    onOpenPanel: () -> Unit,
    onClose: () -> Unit,
) {
    val context = LocalContext.current
    val panelUrl = server.baseUrl + "/admin/"
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(stringResource(R.string.deploy_access_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                AccessValue(
                    text = stringResource(R.string.deploy_detail_panel_url, panelUrl),
                    copyValue = panelUrl,
                )
                AccessValue(
                    text = stringResource(R.string.deploy_detail_admin_token, server.adminToken),
                    copyValue = server.adminToken,
                )
                if (server.nodeToken.isNotBlank()) {
                    AccessValue(
                        text = stringResource(R.string.deploy_detail_node_token, server.nodeToken),
                        copyValue = server.nodeToken,
                    )
                }
                if (server.nodeTokenMissing) {
                    Text(
                        stringResource(R.string.deploy_node_missing_banner),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(top = 12.dp),
                    )
                }
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (canOpenPanel) {
                    Button(onClick = onOpenPanel) {
                        Text(stringResource(R.string.deploy_action_open_panel))
                    }
                }
                TextButton(onClick = onClose) {
                    Text(stringResource(R.string.deploy_keys_close))
                }
            }
        },
    )
}

@Composable
private fun AccessValue(text: String, copyValue: String) {
    val context = LocalContext.current
    Row(
        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SelectionContainer(modifier = Modifier.weight(1f)) {
            Text(
                text,
                style = MaterialTheme.typography.bodySmall,
                fontFamily = FontFamily.Monospace,
            )
        }
        IconButton(onClick = { copySensitive(context, copyValue, R.string.quick_field_copied) }) {
            Icon(
                Icons.Filled.ContentCopy,
                contentDescription = stringResource(R.string.quick_field_copy),
                modifier = Modifier.size(18.dp),
            )
        }
    }
}
