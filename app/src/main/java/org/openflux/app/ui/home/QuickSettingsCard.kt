package org.openflux.app.ui.home

import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.openflux.app.R
import org.openflux.app.data.ManualTransport
import org.openflux.app.data.Profile
import org.openflux.app.data.QuickField
import org.openflux.app.data.QuickFieldError
import org.openflux.app.data.QuickFieldKind
import org.openflux.app.data.QuickLinkRole
import org.openflux.app.data.linkRole
import org.openflux.app.data.quickFieldValue
import org.openflux.app.data.transportLabel
import org.openflux.app.data.validateQuickField
import org.openflux.app.data.withQuickFieldValue

@Composable
fun QuickSettingsCard(
    profile: Profile,
    fields: List<QuickField>,
    tunnelActive: Boolean,
    onSave: (Profile) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (fields.isEmpty()) return
    var expanded by rememberSaveable { mutableStateOf(true) }
    var editing by rememberSaveable(profile.id) { mutableStateOf<String?>(null) }
    val chevronRotation by animateFloatAsState(if (expanded) 180f else 0f, label = "quickSettingsChevron")

    Card(
        modifier = modifier.fillMaxWidth().animateContentSize(),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { expanded = !expanded }
                .padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Icons.Outlined.Tune,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp),
            )
            Spacer(Modifier.width(12.dp))
            Text(
                text = stringResource(R.string.quick_settings_title),
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = transportDisplayName(profile),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
            IconButton(onClick = { expanded = !expanded }) {
                Icon(
                    imageVector = Icons.Filled.ExpandMore,
                    contentDescription = stringResource(
                        if (expanded) R.string.quick_settings_collapse else R.string.quick_settings_expand,
                    ),
                    modifier = Modifier.rotate(chevronRotation),
                )
            }
        }

        AnimatedVisibility(
            visible = expanded,
            enter = expandVertically() + fadeIn(),
            exit = shrinkVertically() + fadeOut(),
        ) {
            Column(
                modifier = Modifier
                    .heightIn(max = 320.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(bottom = 8.dp),
            ) {
                fields.forEachIndexed { index, field ->
                    if (index > 0) {
                        HorizontalDivider(
                            modifier = Modifier.padding(horizontal = 16.dp),
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                        )
                    }
                    if (editing == field.key) {
                        QuickFieldEditor(
                            profile = profile,
                            field = field,
                            tunnelActive = tunnelActive,
                            onCancel = { editing = null },
                            onSave = { updated ->
                                onSave(updated)
                                editing = null
                            },
                        )
                    } else {
                        QuickFieldRow(
                            profile = profile,
                            field = field,
                            onEdit = { editing = field.key },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun QuickFieldRow(profile: Profile, field: QuickField, onEdit: () -> Unit) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val value = profile.quickFieldValue(field)
    val copiedMessage = stringResource(R.string.quick_field_copied)
    val shareTitle = stringResource(R.string.quick_field_share_title)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onEdit)
            .padding(start = 16.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = quickFieldLabel(profile, field),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (value.isEmpty()) {
                Text(
                    text = stringResource(R.string.quick_field_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    fontStyle = FontStyle.Italic,
                    color = MaterialTheme.colorScheme.outline,
                )
            } else {
                Text(
                    text = displayValue(field, value),
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (value.isNotEmpty()) {
            IconButton(onClick = {
                clipboard.setText(AnnotatedString(value))
                Toast.makeText(context, copiedMessage, Toast.LENGTH_SHORT).show()
            }) {
                Icon(
                    imageVector = Icons.Outlined.ContentCopy,
                    contentDescription = stringResource(R.string.quick_field_copy),
                    modifier = Modifier.size(20.dp),
                )
            }
            if (field.kind == QuickFieldKind.URL || field.kind == QuickFieldKind.URL_LIST) {
                IconButton(onClick = { shareText(context, value, shareTitle) }) {
                    Icon(
                        imageVector = Icons.Outlined.Share,
                        contentDescription = stringResource(R.string.quick_field_share),
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }
        IconButton(onClick = onEdit) {
            Icon(
                imageVector = Icons.Outlined.Edit,
                contentDescription = stringResource(R.string.quick_field_edit),
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

@Composable
private fun QuickFieldEditor(
    profile: Profile,
    field: QuickField,
    tunnelActive: Boolean,
    onCancel: () -> Unit,
    onSave: (Profile) -> Unit,
) {
    val original = profile.quickFieldValue(field)
    var draft by rememberSaveable(profile.id, field.key) { mutableStateOf(original) }
    var showOkLogin by rememberSaveable(profile.id, field.key) { mutableStateOf(false) }
    val error = validateQuickField(field, draft)
    val multiline = field.kind == QuickFieldKind.URL_LIST || field.kind == QuickFieldKind.TEXTAREA

    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
        if (field == QuickField.OK_AUTH) {
            FilledTonalButton(
                onClick = { showOkLogin = true },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(stringResource(R.string.ok_login_button))
            }
            Spacer(Modifier.height(8.dp))
        }
        if (showOkLogin) {
            OkLoginDialog(
                onDismiss = { showOkLogin = false },
                onCaptured = { cookies ->
                    draft = cookies
                    showOkLogin = false
                },
            )
        }
        OutlinedTextField(
            value = draft,
            onValueChange = { draft = it },
            label = { Text(quickFieldLabel(profile, field)) },
            isError = error != null && draft.isNotBlank(),
            singleLine = !multiline,
            minLines = if (multiline) 3 else 1,
            maxLines = if (multiline) 6 else 1,
            keyboardOptions = KeyboardOptions(
                keyboardType = when (field.kind) {
                    QuickFieldKind.URL, QuickFieldKind.URL_LIST -> KeyboardType.Uri
                    QuickFieldKind.NUMBER -> KeyboardType.Number
                    QuickFieldKind.SECRET -> KeyboardType.Password
                    QuickFieldKind.TEXTAREA -> KeyboardType.Text
                },
            ),
            supportingText = {
                val text = when {
                    error != null && draft.isNotBlank() -> errorText(error)
                    field.kind == QuickFieldKind.URL_LIST -> stringResource(R.string.quick_field_hint_one_per_line)
                    tunnelActive -> stringResource(R.string.quick_field_next_connection)
                    else -> null
                }
                if (text != null) Text(text)
            },
            modifier = Modifier.fillMaxWidth(),
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(onClick = onCancel) {
                Text(stringResource(R.string.quick_field_cancel))
            }
            Spacer(Modifier.width(8.dp))
            FilledTonalButton(
                onClick = { onSave(profile.withQuickFieldValue(field, draft)) },
                enabled = error == null && draft.trim() != original,
            ) {
                Text(stringResource(R.string.quick_field_save))
            }
        }
    }
}

@Composable
private fun errorText(error: QuickFieldError): String = stringResource(
    when (error) {
        QuickFieldError.INVALID_URL -> R.string.quick_field_error_url
        QuickFieldError.TOO_FEW_URLS -> R.string.quick_field_error_two_urls
        QuickFieldError.NOT_A_NUMBER -> R.string.quick_field_error_number
        QuickFieldError.OUT_OF_RANGE -> R.string.quick_field_error_streams
    },
)

@Composable
fun quickFieldLabel(profile: Profile, field: QuickField): String = stringResource(
    when (field) {
        QuickField.DOC_URL -> when (profile.linkRole()) {
            QuickLinkRole.DOCUMENT -> R.string.quick_field_doc_url_document
            QuickLinkRole.CALL -> R.string.quick_field_doc_url_call
            QuickLinkRole.CONFERENCE -> R.string.quick_field_doc_url_conference
            QuickLinkRole.ROOM -> R.string.quick_field_doc_url_room
        }
        QuickField.DOC_URLS -> R.string.quick_field_doc_urls
        QuickField.MAX_TOKEN -> R.string.quick_field_max_token
        QuickField.MAX_UID -> R.string.quick_field_max_uid
        QuickField.GUEST_TOKENS -> R.string.quick_field_guest_tokens
        QuickField.OK_AUTH -> R.string.quick_field_ok_auth
        QuickField.OK_STREAMS -> R.string.quick_field_ok_streams
    },
)

private fun transportDisplayName(profile: Profile): String = when (profile.manualTransport) {
    ManualTransport.DYNAMIC, ManualTransport.SCRIPT -> profile.scriptId.ifBlank { transportLabel(profile.manualTransport) }
    else -> transportLabel(profile.manualTransport)
}

private fun displayValue(field: QuickField, value: String): String = when (field.kind) {
    QuickFieldKind.SECRET -> "••••••" + value.takeLast(4)
    QuickFieldKind.URL_LIST, QuickFieldKind.TEXTAREA -> {
        val lines = value.lines().filter { it.isNotBlank() }
        if (lines.size > 1) "${lines.first()}  +${lines.size - 1}" else lines.firstOrNull().orEmpty()
    }
    else -> value
}

private fun shareText(context: Context, text: String, title: String) {
    val send = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, text)
    }
    context.startActivity(Intent.createChooser(send, title).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}
