package com.example.ui.livetv

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SportsSoccer
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.NotificationsNone
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.data.football.DateTimeCompat
import com.example.data.local.ChannelWithStreams
import com.example.data.local.FootballMatchEntity
import com.example.data.local.LeagueStandingEntity
import com.example.data.local.MatchHighlightEntity
import com.example.data.local.MatchStreamEntity
import com.example.data.local.MatchWithBroadcasts
import com.example.data.local.SportsChannelHealthEntity
import com.example.ui.components.ChannelLogoBadge
import com.example.ui.components.PlayAllCard
import com.example.ui.theme.LocalPlayAllTokens
import com.example.ui.theme.PlayAllWarningAmber
import java.util.Locale
import java.util.TimeZone

@Composable
fun FootballMatchCard(
    item: MatchWithBroadcasts,
    timeZone: TimeZone = TimeZone.getDefault(),
    favoriteTeamIds: Set<String>,
    isReminderSet: Boolean,
    onOpenDetails: (MatchWithBroadcasts) -> Unit = {},
    onToggleFavoriteTeam: (teamId: String, teamName: String, badgeUrl: String?) -> Unit,
    onToggleReminder: (FootballMatchEntity) -> Unit,
    onWatchLive: (MatchWithBroadcasts) -> Unit,
    onOpenHighlight: (MatchHighlightEntity) -> Unit
) {
    val tokens = LocalPlayAllTokens.current
    val match = item.match
    val verifiedStreams = item.verifiedStreams
    val isLive = match.status == "LIVE" || match.status == "HALFTIME"
    val kickoffLabel = remember(match.kickoffEpochMs, timeZone.id, match.kickoffDatePrecision) {
        if (match.kickoffDatePrecision == "DATE_ONLY") "Time TBD"
        else DateTimeCompat.formatKickoffTime(match.kickoffEpochMs, timeZone, includeDay = true)
    }

    PlayAllCard(
        elevated = isLive,
        onClick = { onOpenDetails(item) },
        modifier = Modifier
            .fillMaxWidth()
            .testTag("football_match_card_${match.matchId}")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Filled.SportsSoccer,
                        contentDescription = null,
                        tint = tokens.selectionAccent,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = match.competitionName,
                        style = MaterialTheme.typography.labelMedium,
                        color = tokens.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Spacer(modifier = Modifier.width(8.dp))

                MatchStatusBadge(
                    status = match.status,
                    minute = match.matchMinute,
                    kickoffLabel = kickoffLabel
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TeamColumn(
                    name = match.homeTeamName,
                    badgeUrl = match.homeTeamBadge,
                    isFavorite = match.homeTeamId in favoriteTeamIds,
                    onToggleFavorite = {
                        onToggleFavoriteTeam(match.homeTeamId, match.homeTeamName, match.homeTeamBadge)
                    },
                    modifier = Modifier.weight(1f)
                )

                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.padding(horizontal = 8.dp)
                ) {
                    if (match.homeScore != null && match.awayScore != null) {
                        Text(
                            text = "${match.homeScore} - ${match.awayScore}",
                            style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                            color = if (isLive) tokens.playAccent else tokens.textPrimary
                        )
                    } else {
                        Text(
                            text = "vs",
                            style = MaterialTheme.typography.titleMedium,
                            color = tokens.textSecondary
                        )
                    }
                    Text(
                        text = kickoffLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = tokens.textSecondary,
                        textAlign = TextAlign.Center
                    )
                }

                TeamColumn(
                    name = match.awayTeamName,
                    badgeUrl = match.awayTeamBadge,
                    isFavorite = match.awayTeamId in favoriteTeamIds,
                    onToggleFavorite = {
                        onToggleFavoriteTeam(match.awayTeamId, match.awayTeamName, match.awayTeamBadge)
                    },
                    modifier = Modifier.weight(1f)
                )
            }

            // Action footer: Reminder + Highlights + Strict Broadcast Gate
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (match.status != "FINISHED" && match.status != "CANCELLED") {
                    OutlinedButton(
                        onClick = { onToggleReminder(match) },
                        shape = RoundedCornerShape(999.dp),
                        border = BorderStroke(
                            1.dp,
                            if (isReminderSet) tokens.selectionAccent else tokens.glassHighlightBorder
                        ),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                        modifier = Modifier.testTag("match_reminder_${match.matchId}")
                    ) {
                        Icon(
                            imageVector = if (isReminderSet) Icons.Filled.NotificationsActive else Icons.Outlined.NotificationsNone,
                            contentDescription = null,
                            tint = if (isReminderSet) tokens.selectionAccent else tokens.textSecondary,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = if (isReminderSet) "Reminded" else "Remind me",
                            style = MaterialTheme.typography.labelMedium,
                            color = if (isReminderSet) tokens.selectionAccent else tokens.textPrimary
                        )
                    }
                }

                val firstHighlight = item.highlights.firstOrNull()
                if (firstHighlight != null) {
                    OutlinedButton(
                        onClick = { onOpenHighlight(firstHighlight) },
                        shape = RoundedCornerShape(999.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                    ) {
                        Text("Highlights", style = MaterialTheme.typography.labelMedium)
                    }
                }

                Spacer(modifier = Modifier.weight(1f))

                if (verifiedStreams.isNotEmpty()) {
                    val primary = verifiedStreams.first()
                    val isExternal = primary.requiresExternalLaunch ||
                        primary.streamType in setOf("YOUTUBE_OFFICIAL", "LICENSED_PARTNER", "EXTERNAL_BROADCASTER")
                    Button(
                        onClick = { onWatchLive(item) },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = tokens.playAccent,
                            contentColor = tokens.onPlayAccent
                        ),
                        shape = RoundedCornerShape(999.dp),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                        modifier = Modifier.testTag("match_watch_live_${match.matchId}")
                    ) {
                        Icon(
                            imageVector = if (isExternal) Icons.AutoMirrored.Filled.OpenInNew else Icons.Filled.PlayArrow,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(if (isExternal) "Open Broadcaster" else "Watch Live", style = MaterialTheme.typography.labelLarge)
                    }
                } else {
                    Text(
                        text = match.broadcasterSummary?.let { "TV: $it" } ?: "No broadcast listed",
                        style = MaterialTheme.typography.labelSmall,
                        color = tokens.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun TeamColumn(
    name: String,
    badgeUrl: String?,
    isFavorite: Boolean,
    onToggleFavorite: () -> Unit,
    modifier: Modifier = Modifier
) {
    val tokens = LocalPlayAllTokens.current
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(contentAlignment = Alignment.TopEnd) {
            TeamBadgeAvatar(name = name, badgeUrl = badgeUrl, sizeDp = 44)
            IconButton(
                onClick = onToggleFavorite,
                modifier = Modifier.size(48.dp)
            ) {
                Icon(
                    imageVector = if (isFavorite) Icons.Filled.Star else Icons.Outlined.StarBorder,
                    contentDescription = if (isFavorite) "Remove $name from favorite teams" else "Favorite $name",
                    tint = if (isFavorite) tokens.playAccent else tokens.textSecondary.copy(alpha = 0.7f),
                    modifier = Modifier.size(18.dp)
                )
            }
        }
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = name,
            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
            color = tokens.textPrimary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center
        )
    }
}

@Composable
fun TeamBadgeAvatar(name: String, badgeUrl: String?, sizeDp: Int = 36) {
    val tokens = LocalPlayAllTokens.current
    val initials = remember(name) {
        name.trim().split(" ").filter { it.isNotBlank() }.take(2)
            .joinToString("") { it.first().uppercaseChar().toString() }.ifBlank { "FC" }
    }
    Surface(
        shape = CircleShape,
        color = tokens.logoBackplate,
        modifier = Modifier.size(sizeDp.dp)
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                text = initials,
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                color = Color(0xFF0C1524)
            )
            if (!badgeUrl.isNullOrBlank()) {
                AsyncImage(
                    model = badgeUrl,
                    contentDescription = "$name badge",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .size((sizeDp - 6).dp)
                        .clip(CircleShape)
                )
            }
        }
    }
}

@Composable
private fun MatchStatusBadge(status: String, minute: String?, kickoffLabel: String) {
    val tokens = LocalPlayAllTokens.current
    val (bg, fg, text) = when (status) {
        "LIVE" -> Triple(tokens.liveBadge, tokens.onLiveBadge, "LIVE ${minute ?: ""}".trim())
        "HALFTIME" -> Triple(PlayAllWarningAmber, Color(0xFF1A1100), "HT")
        "INTERRUPTED" -> Triple(PlayAllWarningAmber, Color(0xFF1A1100), minute ?: "SUSP")
        "FINISHED" -> Triple(tokens.elevatedSurface, tokens.textSecondary, minute ?: "FT")
        "POSTPONED" -> Triple(tokens.elevatedSurface, PlayAllWarningAmber, "PST")
        "CANCELLED" -> Triple(tokens.elevatedSurface, tokens.liveBadge, "CANC")
        else -> Triple(tokens.selectionAccent.copy(alpha = 0.18f), tokens.selectionAccent, kickoffLabel)
    }
    Surface(color = bg, shape = RoundedCornerShape(999.dp)) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
            color = fg,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
        )
    }
}

@Composable
fun StandingsRowCard(
    row: LeagueStandingEntity,
    isFavoriteTeam: Boolean
) {
    val tokens = LocalPlayAllTokens.current
    val isTopFour = row.position in 1..4
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(
                when {
                    isFavoriteTeam -> tokens.selectionAccent.copy(alpha = 0.16f)
                    row.position % 2 == 0 -> tokens.cardSurface
                    else -> tokens.elevatedSurface.copy(alpha = 0.55f)
                }
            )
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .width(26.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(if (isTopFour) tokens.playAccent.copy(alpha = 0.22f) else Color.Transparent)
                .padding(vertical = 2.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = row.position.toString(),
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                color = if (isTopFour) tokens.playAccent else tokens.textSecondary
            )
        }
        Spacer(modifier = Modifier.width(8.dp))
        TeamBadgeAvatar(name = row.teamName, badgeUrl = row.teamBadge, sizeDp = 24)
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = row.teamName,
            style = MaterialTheme.typography.bodySmall.copy(
                fontWeight = if (isFavoriteTeam) FontWeight.Bold else FontWeight.Medium
            ),
            color = tokens.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        Text(row.played.toString(), style = MaterialTheme.typography.labelSmall, color = tokens.textSecondary, modifier = Modifier.width(24.dp), textAlign = TextAlign.End)
        Text(row.goalDiff.let { if (it > 0) "+$it" else "$it" }, style = MaterialTheme.typography.labelSmall, color = tokens.textSecondary, modifier = Modifier.width(30.dp), textAlign = TextAlign.End)
        Text(
            text = row.points.toString(),
            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
            color = tokens.textPrimary,
            modifier = Modifier.width(30.dp),
            textAlign = TextAlign.End
        )
    }
}

@Composable
fun HighlightCard(
    item: MatchHighlightEntity,
    onOpen: () -> Unit
) {
    val tokens = LocalPlayAllTokens.current
    PlayAllCard(onClick = onOpen, modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(width = 96.dp, height = 56.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(tokens.elevatedSurface),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Filled.PlayArrow, contentDescription = null, tint = tokens.playAccent)
                if (!item.thumbnailUrl.isNullOrBlank()) {
                    AsyncImage(
                        model = item.thumbnailUrl,
                        contentDescription = item.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.matchParentSize()
                    )
                }
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = item.title,
                    style = MaterialTheme.typography.titleSmall,
                    color = tokens.textPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = listOfNotNull(item.providerName, item.durationLabel).joinToString(" • "),
                    style = MaterialTheme.typography.bodySmall,
                    color = tokens.textSecondary
                )
            }
            Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = "Open official highlight", tint = tokens.selectionAccent)
        }
    }
}

@Composable
fun SportsChannelRowCard(
    channel: ChannelWithStreams,
    health: SportsChannelHealthEntity?,
    isFavorite: Boolean,
    isPlaying: Boolean,
    onPlay: () -> Unit,
    onToggleFavorite: () -> Unit
) {
    val tokens = LocalPlayAllTokens.current
    PlayAllCard(
        elevated = isPlaying,
        onClick = onPlay,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("sports_channel_${channel.channel.channelKey}")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            ChannelLogoBadge(
                name = channel.channel.name,
                logoUrl = channel.channel.logoUrl,
                size = 46.dp,
                cornerRadius = 10.dp
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = channel.channel.name,
                    style = MaterialTheme.typography.titleSmall,
                    color = tokens.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = "${channel.channel.countryName} • Sports",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (isPlaying) tokens.playAccent else tokens.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (health != null && health.healthStatus != "UNKNOWN") {
                        val badgeColor = when (health.healthStatus) {
                            "HEALTHY" -> tokens.playAccent
                            "DEGRADED" -> PlayAllWarningAmber
                            else -> tokens.liveBadge
                        }
                        Surface(
                            color = badgeColor.copy(alpha = 0.18f),
                            shape = RoundedCornerShape(999.dp)
                        ) {
                            Text(
                                text = health.healthStatus,
                                style = MaterialTheme.typography.labelSmall,
                                color = badgeColor,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
                            )
                        }
                    }
                }
            }
            IconButton(onClick = onToggleFavorite) {
                Icon(
                    imageVector = if (isFavorite) Icons.Filled.Star else Icons.Outlined.StarBorder,
                    contentDescription = "Favorite channel",
                    tint = if (isFavorite) tokens.playAccent else tokens.textSecondary
                )
            }
        }
    }
}

fun streamTypeLabel(stream: MatchStreamEntity): String {
    return when (stream.streamType.uppercase(Locale.ROOT)) {
        "HLS" -> "HLS Live"
        "MPEG_DASH" -> "MPEG-DASH Adaptive"
        "IPTV_ORG_SPORTS" -> "iptv-org Sports"
        "YOUTUBE_OFFICIAL" -> "Official YouTube"
        "LICENSED_PARTNER" -> "Licensed Partner"
        "EXTERNAL_BROADCASTER" -> "Official Broadcaster"
        else -> stream.streamType
    }
}

fun formatLocalKickoff(epochMs: Long): String {
    return DateTimeCompat.formatKickoffTime(epochMs, TimeZone.getDefault(), includeDay = true)
}
