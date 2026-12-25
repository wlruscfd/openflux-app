package org.openflux.app.ui.deploy

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import org.openflux.app.R
import org.openflux.app.data.UsageDay
import java.time.LocalDate
import java.time.format.DateTimeFormatter

private val dayLabelFormat = DateTimeFormatter.ofPattern("MM-dd")

fun zeroFilledUsage(days: List<UsageDay>, count: Int): List<UsageDay> {
    if (count <= 0) return days
    val byDay = days.associateBy { it.day }
    val today = LocalDate.now()
    return (0 until count).map { back ->
        val date = today.minusDays((count - 1 - back).toLong())
        byDay[date.toString()] ?: UsageDay(date.toString(), 0, 0, 0)
    }
}

@Composable
fun DeployUsageTab(viewModel: DeployServerDetailViewModel) {
    val usage by viewModel.usage.collectAsState()
    val keyUsage by viewModel.keyUsage.collectAsState()
    val summary by viewModel.usageSummary.collectAsState()
    val error by viewModel.usageError.collectAsState()
    val days by viewModel.usageDays.collectAsState()
    val keyId by viewModel.usageKeyId.collectAsState()
    val keys by viewModel.keys.collectAsState()

    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        val periods = listOf(7, 30, 90)
        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
            periods.forEachIndexed { index, option ->
                SegmentedButton(
                    selected = days == option,
                    onClick = { viewModel.setUsageDays(option) },
                    shape = SegmentedButtonDefaults.itemShape(index = index, count = periods.size),
                ) { Text("$option ${stringResource(R.string.deploy_usage_days)}") }
            }
        }

        summary?.let { s ->
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StatTile(stringResource(R.string.deploy_usage_total), formatBytes(s.totalBytesSent), Modifier.weight(1f))
                    StatTile(stringResource(R.string.deploy_usage_today), formatBytes(s.todayBytesSent), Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StatTile(stringResource(R.string.deploy_usage_keys), "${s.enabledKeys}/${s.totalKeys}", Modifier.weight(1f))
                    StatTile(stringResource(R.string.deploy_usage_nodes_online), s.onlineNodes.toString(), Modifier.weight(1f))
                }
                if (s.overQuotaKeys > 0) {
                    StatTile(
                        stringResource(R.string.deploy_usage_over_quota),
                        s.overQuotaKeys.toString(),
                        Modifier.fillMaxWidth(),
                        highlight = true,
                    )
                }
            }
        }

        error?.let {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
            ) {
                Text(
                    it,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(12.dp),
                )
            }
        }

        if (keys.isNotEmpty()) {
            Text(
                stringResource(R.string.deploy_usage_key_filter),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(start = 4.dp),
            )
            Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = keyId.isNullOrBlank(),
                    onClick = { viewModel.selectUsageKey("") },
                    label = { Text(stringResource(R.string.deploy_usage_all_keys)) },
                )
                keys.forEach { k ->
                    FilterChip(
                        selected = keyId == k.id,
                        onClick = { viewModel.selectUsageKey(k.id) },
                        label = { Text(k.label.ifBlank { k.id.take(8) }) },
                    )
                }
            }
        }

        val series = zeroFilledUsage(if (keyId.isNullOrBlank()) usage else keyUsage, days)
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.large,
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        ) {
            Column(modifier = Modifier.padding(12.dp)) {
                Text(
                    stringResource(R.string.deploy_usage_chart_title),
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.padding(start = 4.dp, bottom = 8.dp),
                )
                UsageBarChart(series, Modifier.fillMaxWidth().height(160.dp))
                Row(modifier = Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                    series.firstOrNull()?.let {
                        Text(runCatching { LocalDate.parse(it.day).format(dayLabelFormat) }.getOrDefault(it.day), style = MaterialTheme.typography.labelSmall)
                    }
                    series.lastOrNull()?.let {
                        Text(runCatching { LocalDate.parse(it.day).format(dayLabelFormat) }.getOrDefault(it.day), style = MaterialTheme.typography.labelSmall)
                    }
                }
                val total = series.sumOf { it.totalBytes }
                Text(
                    stringResource(R.string.deploy_usage_total_in_period, formatBytes(total)),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
        }

        if (series.all { it.totalBytes == 0L }) {
            Text(
                stringResource(R.string.deploy_usage_no_data_hint),
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

@Composable
private fun StatTile(label: String, value: String, modifier: Modifier = Modifier, highlight: Boolean = false) {
    Card(
        modifier = modifier,
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(
            containerColor = if (highlight) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.surfaceContainerLow,
        ),
    ) {
        Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
            Text(
                label,
                style = MaterialTheme.typography.labelMedium,
                color = if (highlight) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
            Text(
                value,
                style = MaterialTheme.typography.titleLarge,
                color = if (highlight) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
    }
}

@Composable
private fun UsageBarChart(series: List<UsageDay>, modifier: Modifier = Modifier) {
    val barColor = MaterialTheme.colorScheme.primary
    val emptyColor = MaterialTheme.colorScheme.surfaceVariant
    Canvas(modifier = modifier) {
        if (series.isEmpty()) return@Canvas
        val peak = series.maxOf { it.totalBytes }.coerceAtLeast(1L)
        val slot = size.width / series.size
        val barWidth = (slot * 0.7f).coerceAtLeast(1f)
        series.forEachIndexed { index, day ->
            val x = index * slot + (slot - barWidth) / 2f
            val ratio = day.totalBytes.toFloat() / peak.toFloat()
            val barHeight = (size.height * ratio).coerceAtLeast(if (day.totalBytes > 0) 2f else 1f)
            val top = size.height - barHeight
            drawLine(
                color = if (day.totalBytes > 0) barColor else emptyColor,
                start = Offset(x, top),
                end = Offset(x + barWidth, top),
                strokeWidth = barHeight.coerceAtLeast(2f),
                cap = StrokeCap.Butt,
            )
        }
    }
}
