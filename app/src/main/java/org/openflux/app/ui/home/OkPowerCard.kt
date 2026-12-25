package org.openflux.app.ui.home

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import org.openflux.app.R
import org.openflux.app.data.Profile
import org.openflux.app.data.QuickField
import org.openflux.app.data.okStreams
import org.openflux.app.data.withQuickFieldValue

@Composable
fun OkPowerCard(
    profile: Profile,
    tunnelActive: Boolean,
    onSave: (Profile) -> Unit,
    modifier: Modifier = Modifier,
) {
    var power by remember(profile.id) { mutableFloatStateOf(profile.okStreams().toFloat()) }
    val current = power.toInt()

    Card(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.power_title),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = current.toString(),
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            Slider(
                value = power,
                onValueChange = { power = it },
                valueRange = 1f..16f,
                steps = 14,
                onValueChangeFinished = {
                    onSave(profile.withQuickFieldValue(QuickField.OK_STREAMS, current.toString()))
                },
            )
            Text(
                text = stringResource(R.string.power_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (tunnelActive) {
                Text(
                    text = stringResource(R.string.quick_field_next_connection),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
