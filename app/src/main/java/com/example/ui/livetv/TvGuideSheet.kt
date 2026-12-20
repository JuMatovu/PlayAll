package com.example.ui.livetv

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.outlined.NotificationsNone
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.local.ChannelWithStreams
import com.example.data.local.XmltvProgramEntity
import com.example.ui.components.ChannelLogoBadge
import com.example.ui.theme.LocalPlayAllTokens
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * Sticky-time phone EPG TV Guide sheet featuring:
 * - Day navigation (Yesterday / Today / Tomorrow)
 * - Sticky top hourly axis synchronized horizontally across channel rows
 * - Vertical "Now" marker line + "Jump to now" pill
 * - Per-channel program blocks or honest "Schedule unavailable" indicator
 * - Program detail dialog with Watch Channel & Remind me toggle
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TvGuideSheet(
    channels: List<ChannelWithStreams>,
    programs: List<XmltvProgramEntity>,
    dayOffset: Int,
    reminderKeys: Set<String>,
    onSelectDayOffset: (Int) -> Unit,
    onPlayChannel: (ChannelWithStreams) -> Unit,
    onToggleProgramReminder: (XmltvProgramEntity, String) -> Unit,
    onDismiss: () -> Unit
) {
    val tokens = LocalPlayAllTokens.current
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val horizontalScroll = rememberScrollState()

    var selectedProgramPair by remember { mutableStateOf<Pair<XmltvProgramEntity, ChannelWithStreams>?>(null) }

    val hourWidthDp = 160.dp
    val totalGridWidth = hourWidthDp * 24

    val dayBounds = remember(dayOffset) {
        val cal = Calendar.getInstance().apply {
            add(Calendar.DAY_OF_YEAR, dayOffset)
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val start = cal.timeInMillis
        cal.add(Calendar.DAY_OF_YEAR, 1)
        start to cal.timeInMillis
    }

    val nowMs = System.currentTimeMillis()
    val isToday = dayOffset == 0 && nowMs in dayBounds.first..dayBounds.second
    val nowFractionOfDay = ((nowMs - dayBounds.first).toFloat() / (24f * 3600_000f)).coerceIn(0f, 1f)
    val totalGridPx = with(density) { totalGridWidth.toPx() }
    val scrollToNow = {
        scope.launch {
            val targetPx = ((nowFractionOfDay * totalGridPx) - 120f).toInt().coerceAtLeast(0)
            horizontalScroll.animateScrollTo(targetPx)
        }
    }

    LaunchedEffect(dayOffset) {
        if (dayOffset == 0) {
            val targetPx = ((nowFractionOfDay * totalGridPx) - 120f).toInt().coerceAtLeast(0)
            horizontalScroll.scrollTo(targetPx)
        } else {
            horizontalScroll.scrollTo(0)
        }
    }

    val programsById = remember(programs) {
        val map = HashMap<String, MutableList<XmltvProgramEntity>>()
        programs.forEach { p ->
            val key = p.channelId.lowercase(Locale.ROOT)
            map.getOrPut(key) { ArrayList() }.add(p)
            val base = key.substringBefore("@")
            if (base != key) map.getOrPut(base) { ArrayList() }.add(p)
        }
        map
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = tokens.canvas,
        contentColor = tokens.textPrimary
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(bottom = 16.dp)
                .testTag("tv_guide_sheet")
        ) {
            // Guide Header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column {
                    Text("TV Guide", style = MaterialTheme.typography.titleLarge, color = tokens.textPrimary)
                    Text(
                        "${channels.size} stations • Local schedule times",
                        style = MaterialTheme.typography.bodySmall,
                        color = tokens.textSecondary
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (dayOffset == 0) {
                        OutlinedButton(
                            onClick = { scrollToNow() },
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                            modifier = Modifier.testTag("tv_guide_jump_now")
                        ) {
                            Icon(Icons.Filled.Schedule, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Jump to now", style = MaterialTheme.typography.labelMedium)
                        }
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Filled.Close, contentDescription = "Close TV Guide", tint = tokens.textPrimary)
                    }
                }
            }

            // Day Filter Chips
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf(-1 to "Yesterday", 0 to "Today", 1 to "Tomorrow").forEach { (offset, label) ->
                    FilterChip(
                        selected = dayOffset == offset,
                        onClick = { onSelectDayOffset(offset) },
                        label = { Text(label) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = tokens.playAccent,
                            selectedLabelColor = tokens.onPlayAccent,
                            containerColor = tokens.cardSurface,
                            labelColor = tokens.textPrimary
                        ),
                        modifier = Modifier.testTag("tv_guide_day_$offset")
                    )
                }
            }

            // Sticky Top Hour Axis Header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(tokens.elevatedSurface)
                    .padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .width(110.dp)
                        .padding(start = 16.dp, end = 6.dp)
                ) {
                    Text(
                        text = "Channel",
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = tokens.textSecondary
                    )
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .horizontalScroll(horizontalScroll)
                ) {
                    Box(modifier = Modifier.width(totalGridWidth)) {
                        Row {
                            for (hour in 0..23) {
                                Box(
                                    modifier = Modifier
                                        .width(hourWidthDp)
                                        .padding(start = 4.dp)
                                ) {
                                    Text(
                                        text = String.format(Locale.US, "%02d:00", hour),
                                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                        color = tokens.textPrimary
                                    )
                                }
                            }
                        }
                        if (isToday) {
                            val markerX = totalGridWidth * nowFractionOfDay
                            Box(
                                modifier = Modifier
                                    .offset(x = markerX)
                                    .width(2.dp)
                                    .height(20.dp)
                                    .background(tokens.playAccent)
                            )
                        }
                    }
                }
            }

            // Scrollable Channels + Synchronized EPG Timeline Rows
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                items(channels, key = { it.channel.channelKey }) { ch ->
                    val lookupKey = (ch.channel.epgChannelId?.takeIf { it.isNotBlank() } ?: ch.channel.tvgId)
                        ?.lowercase(Locale.ROOT)
                    val chPrograms = lookupKey?.let { key ->
                        programsById[key] ?: programsById[key.substringBefore("@")]
                    }.orEmpty().sortedBy { it.startEpochMs }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(68.dp)
                            .background(tokens.cardSurface.copy(alpha = 0.6f)),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        // Left Sticky Station Badge Column
                        Surface(
                            onClick = { onPlayChannel(ch) },
                            color = tokens.elevatedSurface,
                            modifier = Modifier
                                .width(110.dp)
                                .fillMaxHeight()
                                .padding(4.dp),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(horizontal = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                ChannelLogoBadge(name = ch.channel.name, logoUrl = ch.channel.logoUrl, size = 28.dp, cornerRadius = 6.dp)
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = ch.channel.name,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = tokens.textPrimary,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        // Horizontal Program Timeline Row
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .horizontalScroll(horizontalScroll)
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(totalGridWidth)
                                    .fillMaxHeight()
                                    .padding(vertical = 4.dp)
                            ) {
                                if (chPrograms.isEmpty()) {
                                    Surface(
                                        onClick = { onPlayChannel(ch) },
                                        color = tokens.elevatedSurface.copy(alpha = 0.5f),
                                        shape = RoundedCornerShape(10.dp),
                                        modifier = Modifier
                                            .fillMaxHeight()
                                            .width(hourWidthDp * 3)
                                            .padding(horizontal = 4.dp)
                                    ) {
                                        Box(contentAlignment = Alignment.CenterStart, modifier = Modifier.padding(horizontal = 12.dp)) {
                                            Text(
                                                text = "Schedule unavailable • Tap to play station",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = tokens.textSecondary
                                            )
                                        }
                                    }
                                } else {
                                    chPrograms.forEach { prog ->
                                        val clampedStart = prog.startEpochMs.coerceIn(dayBounds.first, dayBounds.second)
                                        val clampedEnd = prog.endEpochMs.coerceIn(clampedStart + 60_000L, dayBounds.second)
                                        val startFrac = (clampedStart - dayBounds.first).toFloat() / (24f * 3600_000f)
                                        val widthFrac = ((clampedEnd - clampedStart).toFloat() / (24f * 3600_000f)).coerceAtLeast(0.015f)
                                        val offsetDp = totalGridWidth * startFrac
                                        val blockWidthDp = (totalGridWidth * widthFrac).coerceAtLeast(72.dp)
                                        val isNow = nowMs in prog.startEpochMs..prog.endEpochMs
                                        val key = "${prog.channelId}|${prog.startEpochMs}"
                                        val hasRem = key in reminderKeys

                                        Surface(
                                            onClick = { selectedProgramPair = prog to ch },
                                            color = if (isNow) tokens.selectionAccent.copy(alpha = 0.28f) else tokens.elevatedSurface,
                                            border = BorderStroke(
                                                width = if (isNow) 1.5.dp else 0.75.dp,
                                                color = if (isNow) tokens.playAccent else tokens.glassHighlightBorder.copy(alpha = 0.35f)
                                            ),
                                            shape = RoundedCornerShape(10.dp),
                                            modifier = Modifier
                                                .offset(x = offsetDp)
                                                .width(blockWidthDp)
                                                .fillMaxHeight()
                                                .padding(horizontal = 2.dp)
                                        ) {
                                            Column(
                                                modifier = Modifier
                                                    .fillMaxSize()
                                                    .padding(horizontal = 8.dp, vertical = 4.dp),
                                                verticalArrangement = Arrangement.Center
                                            ) {
                                                Row(verticalAlignment = Alignment.CenterVertically) {
                                                    Text(
                                                        text = prog.title,
                                                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = if (isNow) FontWeight.Bold else FontWeight.Medium),
                                                        color = tokens.textPrimary,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis,
                                                        modifier = Modifier.weight(1f)
                                                    )
                                                    if (hasRem) {
                                                        Icon(
                                                            Icons.Filled.NotificationsActive,
                                                            contentDescription = "Reminder set",
                                                            tint = tokens.playAccent,
                                                            modifier = Modifier.size(14.dp)
                                                        )
                                                    }
                                                }
                                                Text(
                                                    text = formatProgWindow(prog.startEpochMs, prog.endEpochMs) +
                                                        (prog.category?.let { " • $it" } ?: ""),
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = if (isNow) tokens.playAccent else tokens.textSecondary,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                        }
                                    }
                                }

                                if (isToday) {
                                    Box(
                                        modifier = Modifier
                                            .offset(x = totalGridWidth * nowFractionOfDay)
                                            .width(2.dp)
                                            .fillMaxHeight()
                                            .clip(RoundedCornerShape(1.dp))
                                            .background(tokens.playAccent)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    selectedProgramPair?.let { (prog, ch) ->
        val remKey = "${prog.channelId}|${prog.startEpochMs}"
        val hasRem = remKey in reminderKeys
        AlertDialog(
            onDismissRequest = { selectedProgramPair = null },
            title = { Text(prog.title) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "${ch.channel.name} • ${formatProgWindow(prog.startEpochMs, prog.endEpochMs)}",
                        style = MaterialTheme.typography.labelLarge,
                        color = tokens.playAccent
                    )
                    prog.category?.let {
                        Text("Category: $it", style = MaterialTheme.typography.bodySmall, color = tokens.textSecondary)
                    }
                    Text(
                        text = prog.description ?: "No program synopsis provided by EPG feed.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = tokens.textPrimary
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        selectedProgramPair = null
                        onDismiss()
                        onPlayChannel(ch)
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = tokens.playAccent, contentColor = tokens.onPlayAccent)
                ) {
                    Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Watch Channel")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        onToggleProgramReminder(prog, ch.channel.name)
                        selectedProgramPair = null
                    }
                ) {
                    Icon(
                        imageVector = if (hasRem) Icons.Filled.NotificationsActive else Icons.Outlined.NotificationsNone,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(if (hasRem) "Cancel Reminder" else "Remind Me")
                }
            }
        )
    }
}

fun formatProgWindow(startMs: Long, endMs: Long): String {
    val fmt = SimpleDateFormat("HH:mm", Locale.getDefault())
    return "${fmt.format(Date(startMs))} - ${fmt.format(Date(endMs))}"
}
