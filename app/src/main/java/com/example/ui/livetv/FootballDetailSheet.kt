package com.example.ui.livetv

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SportsSoccer
import androidx.compose.material.icons.filled.Stadium
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.data.football.DateTimeCompat
import com.example.data.football.MatchDetailPayload
import com.example.data.local.FootballMatchEntity
import com.example.data.local.MatchWithBroadcasts
import com.example.ui.theme.LocalPlayAllTokens
import java.util.TimeZone

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FootballMatchDetailSheet(
    item: MatchWithBroadcasts,
    detail: MatchDetailPayload?,
    isLoadingDetail: Boolean,
    timeZone: TimeZone,
    isReminderSet: Boolean,
    defaultReminderMinutes: Int,
    onSetReminderWithOffset: (FootballMatchEntity, Int) -> Unit,
    onWatchLive: (MatchWithBroadcasts) -> Unit,
    onDismiss: () -> Unit
) {
    val tokens = LocalPlayAllTokens.current
    val match = item.match
    var selectedTabIdx by remember { mutableIntStateOf(0) }
    var chosenLeadMin by remember(defaultReminderMinutes) { mutableIntStateOf(defaultReminderMinutes) }

    val allBroadcasters = remember(match.broadcasterSummary, detail?.broadcasters) {
        val set = LinkedHashSet<String>()
        match.broadcasterSummary?.split(",")?.map { it.trim() }?.filter { it.isNotBlank() }?.let { set.addAll(it) }
        detail?.broadcasters?.let { set.addAll(it) }
        set.toList()
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = tokens.elevatedSurface,
        contentColor = tokens.textPrimary
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Text(
                    text = "${match.competitionName} • ${DateTimeCompat.formatKickoffTime(match.kickoffEpochMs, timeZone, includeDay = true)}",
                    style = MaterialTheme.typography.labelMedium,
                    color = tokens.textSecondary
                )
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                        TeamBadgeAvatar(match.homeTeamName, match.homeTeamBadge, sizeDp = 48)
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(match.homeTeamName, style = MaterialTheme.typography.titleSmall, textAlign = TextAlign.Center)
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(horizontal = 12.dp)) {
                        val scoreText = if (match.homeScore != null && match.awayScore != null) {
                            "${match.homeScore} - ${match.awayScore}"
                        } else "vs"
                        Text(scoreText, style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold), color = tokens.playAccent)
                        Text(
                            text = match.matchMinute ?: match.status,
                            style = MaterialTheme.typography.labelSmall,
                            color = tokens.textSecondary
                        )
                    }
                    Column(modifier = Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                        TeamBadgeAvatar(match.awayTeamName, match.awayTeamBadge, sizeDp = 48)
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(match.awayTeamName, style = MaterialTheme.typography.titleSmall, textAlign = TextAlign.Center)
                    }
                }
            }

            // Venue & Broadcaster attribution
            item {
                Surface(color = tokens.cardSurface, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        val venue = detail?.venue ?: match.venue
                        if (!venue.isNullOrBlank()) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Icon(Icons.Filled.Stadium, contentDescription = null, tint = tokens.selectionAccent, modifier = Modifier.size(16.dp))
                                Text(venue, style = MaterialTheme.typography.bodySmall, color = tokens.textSecondary)
                            }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Filled.Tv, contentDescription = null, tint = tokens.playAccent, modifier = Modifier.size(16.dp))
                            val bcText = when {
                                item.verifiedStreams.isNotEmpty() -> "Verified broadcast: ${item.verifiedStreams.joinToString { it.providerName }}"
                                allBroadcasters.isNotEmpty() -> "Listed TV broadcaster: ${allBroadcasters.joinToString()} (no stream URL linked)"
                                else -> "No broadcast listed for this fixture"
                            }
                            Text(bcText, style = MaterialTheme.typography.bodySmall, color = tokens.textPrimary)
                        }
                        if (item.verifiedStreams.isNotEmpty()) {
                            Button(
                                onClick = {
                                    onDismiss()
                                    onWatchLive(item)
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = tokens.playAccent, contentColor = tokens.onPlayAccent),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(Icons.Filled.PlayArrow, contentDescription = null)
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Watch Live")
                            }
                        }
                    }
                }
            }

            // Reminder timing selector
            item {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Icon(Icons.Filled.NotificationsActive, contentDescription = null, tint = tokens.selectionAccent, modifier = Modifier.size(16.dp))
                        Text("Match reminder timing", style = MaterialTheme.typography.labelLarge)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(0, 5, 10, 15, 30).forEach { min ->
                            FilterChip(
                                selected = chosenLeadMin == min,
                                onClick = { chosenLeadMin = min },
                                label = { Text(if (min == 0) "Kickoff" else "${min}m") }
                            )
                        }
                    }
                    OutlinedButton(
                        onClick = { onSetReminderWithOffset(match, chosenLeadMin) },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(if (isReminderSet) "Cancel Reminder" else "Set Reminder (${if (chosenLeadMin == 0) "at kickoff" else "${chosenLeadMin}m before"})")
                    }
                }
            }

            // Detail tabs: Events vs Lineups
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = selectedTabIdx == 0, onClick = { selectedTabIdx = 0 }, label = { Text("Timeline") })
                    FilterChip(selected = selectedTabIdx == 1, onClick = { selectedTabIdx = 1 }, label = { Text("Lineups") })
                }
            }

            if (isLoadingDetail) {
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 16.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp, color = tokens.playAccent)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Loading match report...", style = MaterialTheme.typography.bodySmall, color = tokens.textSecondary)
                    }
                }
            } else if (selectedTabIdx == 0) {
                val events = detail?.events.orEmpty()
                if (events.isEmpty()) {
                    item {
                        Text(
                            text = "No match events published yet.",
                            style = MaterialTheme.typography.bodySmall,
                            color = tokens.textSecondary,
                            modifier = Modifier.padding(vertical = 8.dp)
                        )
                    }
                } else {
                    items(events) { ev ->
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Surface(color = tokens.cardSurface, shape = RoundedCornerShape(6.dp)) {
                                Text(
                                    text = ev.minute,
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                    color = tokens.playAccent,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)
                                )
                            }
                            Spacer(modifier = Modifier.width(10.dp))
                            Icon(Icons.Filled.SportsSoccer, contentDescription = null, tint = tokens.selectionAccent, modifier = Modifier.size(15.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text("${ev.playerName} (${ev.type.replace('_', ' ')})", style = MaterialTheme.typography.bodySmall, color = tokens.textPrimary)
                                if (!ev.detail.isNullOrBlank()) {
                                    Text(ev.detail, style = MaterialTheme.typography.labelSmall, color = tokens.textSecondary)
                                }
                            }
                        }
                    }
                }
            } else {
                val home = detail?.homeLineup
                val away = detail?.awayLineup
                if (home == null && away == null) {
                    item {
                        Text(
                            text = "Official lineups are not published yet for this fixture.",
                            style = MaterialTheme.typography.bodySmall,
                            color = tokens.textSecondary,
                            modifier = Modifier.padding(vertical = 8.dp)
                        )
                    }
                } else {
                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            listOfNotNull(home, away).forEach { side ->
                                Text(
                                    text = listOfNotNull(side.teamName, side.formation).joinToString(" • "),
                                    style = MaterialTheme.typography.titleSmall,
                                    color = tokens.playAccent
                                )
                                val starters = side.players.filter { it.isStarter }
                                val subs = side.players.filter { !it.isStarter }
                                starters.forEach { p ->
                                    Text(
                                        text = "${p.jersey ?: "-"}  ${p.name} ${p.position?.let { "($it)" }.orEmpty()}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = tokens.textPrimary
                                    )
                                }
                                if (subs.isNotEmpty()) {
                                    Text("Substitutes: ${subs.joinToString { it.name }}", style = MaterialTheme.typography.labelSmall, color = tokens.textSecondary)
                                }
                                HorizontalDivider(color = tokens.glassHighlightBorder.copy(alpha = 0.25f))
                            }
                        }
                    }
                }
            }

            item { Spacer(modifier = Modifier.height(16.dp)) }
        }
    }
}
