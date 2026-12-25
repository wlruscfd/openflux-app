package org.openflux.app.ui.profiles

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import org.openflux.app.R
import org.openflux.app.data.Profile
import org.openflux.app.data.availableQuickFields
import org.openflux.app.data.resolveQuickFields
import org.openflux.app.ui.home.quickFieldLabel

@Composable
fun QuickFieldPinSection(
    profile: Profile,
    pinnedKeys: Set<String>?,
    onChange: (Set<String>) -> Unit,
) {
    val available = profile.availableQuickFields()
    if (available.isEmpty()) return
    val pinned = profile.resolveQuickFields(pinnedKeys).map { it.key }.toSet()

    Column(modifier = Modifier.fillMaxWidth().padding(top = 20.dp)) {
        Text(stringResource(R.string.profile_edit_quick_fields))
        Text(
            stringResource(R.string.profile_edit_quick_fields_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            available.forEach { field ->
                val selected = field.key in pinned
                FilterChip(
                    selected = selected,
                    onClick = { onChange(if (selected) pinned - field.key else pinned + field.key) },
                    label = { Text(quickFieldLabel(profile, field)) },
                    leadingIcon = {
                        Icon(
                            imageVector = if (selected) Icons.Filled.Star else Icons.Outlined.StarOutline,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                    },
                )
            }
        }
    }
}
