package com.nuvio.app.features.calendar

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SportsSoccer
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.core.ui.NuvioAsyncImage
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.features.iptv.IptvRepository
import com.nuvio.app.features.player.PlayerLaunch
import com.nuvio.app.features.sports.SportsRepository
import com.nuvio.app.features.sports.SportsTime
import com.nuvio.app.features.sports.relativeDayLabel
import kotlinx.coroutines.delay

private enum class CalendarFilter(val label: String) {
    ALL("All"),
    SPORTS("Sports"),
    SHOWS("Shows"),
    ON_TV("On my TV"),
    FOLLOWING("Following"),
}

/**
 * One day at a time: games from the Sports feed plus the shows in the user's own
 * guide. It never downloads a guide by itself; it uses the listings Live TV keeps.
 */
@Composable
internal fun CalendarTabScreen(
    modifier: Modifier = Modifier,
    topChromePadding: androidx.compose.ui.unit.Dp? = null,
    onPlay: (PlayerLaunch) -> Unit,
    onOpenLiveTv: () -> Unit,
    onOpenSports: (String) -> Unit,
) {
    val sports by SportsRepository.uiState.collectAsStateWithLifecycle()
    val iptv by IptvRepository.uiState.collectAsStateWithLifecycle()
    val tokens = MaterialTheme.nuvio
    val today = SportsTime.todayIso()
    var filter by remember { mutableStateOf(CalendarFilter.ALL) }
    var nowMs by remember { mutableStateOf(SportsTime.nowMs()) }

    LaunchedEffect(Unit) {
        IptvRepository.ensureLoaded()
        SportsRepository.ensureLoaded()
        if (SportsRepository.uiState.value.day.isBlank()) {
            SportsRepository.selectDay(SportsTime.todayIso())
        }
    }
    LaunchedEffect(Unit) {
        while (true) {
            delay(60_000)
            nowMs = SportsTime.nowMs()
        }
    }

    val day = sports.day.ifBlank { today }
    val days = remember(today) { (0 until 7).map { offset -> SportsTime.shiftIso(today, offset - 3) } }
    val following = remember(sports.follows) { sports.follows.map { it.teamKey }.toSet() }
    // Do not leave the filter on Following after the last team is unfollowed.
    val effectiveFilter = if (following.isEmpty() && filter == CalendarFilter.FOLLOWING) {
        CalendarFilter.ALL
    } else {
        filter
    }
    val visibleChannels = remember(iptv.channels, iptv.hiddenChannels, iptv.hiddenGroups) {
        iptv.channels.filterNot { channel ->
            channel.key in iptv.hiddenChannels || channel.groupId in iptv.hiddenGroups
        }
    }
    val followedGameIds = remember(sports.games, following) {
        sports.games
            .filter { game -> game.teams.any { it.key in following } }
            .map { it.id }
            .toSet()
    }
    val entries = remember(
        day,
        sports.games,
        visibleChannels,
        iptv.programmes,
        nowMs,
    ) {
        buildCalendarEntries(
            day = day,
            nowMs = nowMs,
            games = sports.games,
            channels = visibleChannels,
            programmes = iptv.programmes,
            hiddenChannels = emptySet(),
            hiddenGroups = emptySet(),
            dayOf = SportsTime.isoOf,
        )
    }
    val counts = mapOf(
        CalendarFilter.ALL to entries.size,
        CalendarFilter.SPORTS to entries.count { it.kind == CalendarKind.SPORTS },
        CalendarFilter.SHOWS to entries.count { it.kind == CalendarKind.SHOW },
        CalendarFilter.ON_TV to entries.count { it.kind == CalendarKind.SHOW },
        CalendarFilter.FOLLOWING to entries.count {
            val gameId = it.gameId
            it.kind == CalendarKind.SPORTS && gameId != null && gameId in followedGameIds
        },
    )
    val shown = when (effectiveFilter) {
        CalendarFilter.SPORTS -> entries.filter { it.kind == CalendarKind.SPORTS }
        CalendarFilter.SHOWS -> entries.filter { it.kind == CalendarKind.SHOW }
        CalendarFilter.ON_TV -> entries.filter { it.kind == CalendarKind.SHOW }
        CalendarFilter.FOLLOWING -> entries.filter {
            val gameId = it.gameId
            it.kind == CalendarKind.SPORTS && gameId != null && gameId in followedGameIds
        }
        CalendarFilter.ALL -> entries
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(tokens.colors.background)
            .padding(top = topChromePadding ?: 24.dp)
            .padding(horizontal = 24.dp, vertical = 12.dp),
    ) {
        CalendarHeader(
            loading = sports.loading,
            onRefresh = {
                SportsRepository.refresh()
                IptvRepository.refreshGuides(force = false)
            },
            onOpenLiveTv = onOpenLiveTv,
        )
        Spacer(Modifier.height(12.dp))
        DayStrip(
            days = days,
            today = today,
            selected = day,
            onSelect = { selected -> SportsRepository.selectDay(selected) },
        )
        Spacer(Modifier.height(10.dp))
        FilterStrip(
            filter = effectiveFilter,
            counts = counts,
            showFollowing = following.isNotEmpty(),
            onSelect = { filter = it },
        )
        Spacer(Modifier.height(12.dp))
        if (!sports.error.isNullOrBlank()) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = tokens.colors.danger.copy(alpha = 0.16f),
            ) {
                Text(
                    text = sports.error.orEmpty(),
                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                    color = tokens.colors.danger,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            Spacer(Modifier.height(10.dp))
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = if (shown.isEmpty() && sports.loading) "Loading…" else countLabel(shown.size, "entry"),
                style = MaterialTheme.typography.labelMedium,
                color = tokens.colors.textMuted,
            )
            Spacer(Modifier.weight(1f))
            if (sports.loading) {
                CircularProgressIndicator(
                    modifier = Modifier.size(16.dp),
                    strokeWidth = 2.dp,
                    color = tokens.colors.accent,
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        if (shown.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        imageVector = Icons.Filled.CalendarMonth,
                        contentDescription = null,
                        tint = tokens.colors.textDisabled,
                        modifier = Modifier.size(42.dp),
                    )
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = when {
                            sports.loading -> "Loading the day…"
                            effectiveFilter == CalendarFilter.ALL -> "Nothing scheduled for this day"
                            else -> "Nothing in ${effectiveFilter.label} for this day"
                        },
                        style = MaterialTheme.typography.titleMedium,
                        color = tokens.colors.textSecondary,
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = if (sports.loading) {
                            "Waiting for the Sports feed and your guide."
                        } else {
                            calendarEmptyHint(effectiveFilter, visibleChannels.isEmpty())
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = tokens.colors.textMuted,
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        if (!sports.loading && effectiveFilter != CalendarFilter.ALL) {
                            TextButton(onClick = { filter = CalendarFilter.ALL }) {
                                Text("Show all")
                            }
                        }
                        TextButton(onClick = onOpenLiveTv) { Text("Open Live TV") }
                    }
                }
            }
        } else {
            LazyColumn(Modifier.fillMaxSize()) {
                items(items = shown, key = { it.key }) { entry ->
                    val live = if (entry.kind == CalendarKind.SPORTS) {
                        entry.live
                    } else {
                        nowMs >= entry.startMs && nowMs < entry.stopMs
                    }
                    CalendarRow(
                        entry = entry,
                        live = live,
                        onClick = {
                            when (entry.kind) {
                                CalendarKind.SPORTS -> entry.gameId?.let(onOpenSports)
                                CalendarKind.SHOW -> {
                                    val channel = entry.channel
                                    val launch = channel?.let { IptvRepository.channelLaunch(it) }
                                    if (live && channel != null && launch != null) {
                                        IptvRepository.markRecent(channel)
                                        onPlay(launch)
                                    } else {
                                        onOpenLiveTv()
                                    }
                                }
                            }
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun CalendarHeader(
    loading: Boolean,
    onRefresh: () -> Unit,
    onOpenLiveTv: () -> Unit,
) {
    val tokens = MaterialTheme.nuvio
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(
            imageVector = Icons.Filled.CalendarMonth,
            contentDescription = null,
            tint = tokens.colors.accent,
            modifier = Modifier.size(30.dp),
        )
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = "Calendar",
                style = MaterialTheme.typography.titleLarge,
                color = tokens.colors.textPrimary,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = "Sports and your own guide, one day at a time",
                style = MaterialTheme.typography.bodySmall,
                color = tokens.colors.textMuted,
            )
        }
        TextButton(onClick = onOpenLiveTv) {
            Text("Live TV", color = tokens.colors.textSecondary)
        }
        IconButton(onClick = onRefresh, enabled = !loading) {
            Icon(
                imageVector = Icons.Filled.Refresh,
                contentDescription = "Refresh",
                tint = tokens.colors.textMuted,
            )
        }
    }
}

@Composable
private fun DayStrip(
    days: List<String>,
    today: String,
    selected: String,
    onSelect: (String) -> Unit,
) {
    val tokens = MaterialTheme.nuvio
    Row(
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        days.forEach { day ->
            val isSelected = day == selected
            Surface(
                onClick = { onSelect(day) },
                shape = RoundedCornerShape(12.dp),
                color = if (isSelected) tokens.colors.accent else tokens.colors.surfaceCard,
            ) {
                Column(Modifier.padding(horizontal = 14.dp, vertical = 7.dp)) {
                    Text(
                        text = relativeDayLabel(day, today, SportsTime.shiftIso),
                        color = if (isSelected) tokens.colors.onAccent else tokens.colors.textSecondary,
                        style = MaterialTheme.typography.labelMedium,
                    )
                    Text(
                        text = SportsTime.dayLabel(day).substringBefore(','),
                        color = if (isSelected) tokens.colors.onAccent.copy(alpha = 0.8f) else tokens.colors.textMuted,
                        style = MaterialTheme.typography.labelSmall,
                    )
                }
            }
        }
    }
}

@Composable
private fun FilterStrip(
    filter: CalendarFilter,
    counts: Map<CalendarFilter, Int>,
    showFollowing: Boolean,
    onSelect: (CalendarFilter) -> Unit,
) {
    val tokens = MaterialTheme.nuvio
    val filters = if (showFollowing) CalendarFilter.entries else CalendarFilter.entries.filterNot {
        it == CalendarFilter.FOLLOWING
    }
    Row(
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        filters.forEach { option ->
            val selected = option == filter
            Surface(
                onClick = { onSelect(option) },
                shape = RoundedCornerShape(10.dp),
                color = if (selected) tokens.colors.accent else tokens.colors.surfaceCard,
            ) {
                Text(
                    text = "${option.label} ${counts[option] ?: 0}",
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                    color = if (selected) tokens.colors.onAccent else tokens.colors.textSecondary,
                    style = MaterialTheme.typography.labelMedium,
                )
            }
        }
    }
}

private fun countLabel(count: Int, singular: String): String =
    if (count == 1) "1 $singular" else "$count ${singular}s"

private fun calendarEmptyHint(filter: CalendarFilter, noChannels: Boolean): String = when (filter) {
    CalendarFilter.ALL -> if (noChannels) {
        "Add an IPTV source in Live TV to see your guide here."
    } else {
        "Pick another day, or refresh the Sports feed and guide."
    }
    CalendarFilter.SPORTS -> "No games here. Pick another day, or choose Show all."
    CalendarFilter.SHOWS -> if (noChannels) {
        "Add a guide in Live TV to see shows here, or choose Show all."
    } else {
        "No guide shows here. Refresh the guide in Live TV, or choose Show all."
    }
    CalendarFilter.ON_TV -> "Nothing is live right now. Choose Show all to see games and shows later today."
    CalendarFilter.FOLLOWING -> "None of your followed teams play here. Choose Show all, or follow a team in Sports."
}

@Composable
private fun CalendarRow(entry: CalendarEntry, live: Boolean, onClick: () -> Unit) {
    val tokens = MaterialTheme.nuvio
    val isSports = entry.kind == CalendarKind.SPORTS
    Surface(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
        shape = RoundedCornerShape(14.dp),
        color = if (live) tokens.colors.accent.copy(alpha = 0.12f) else tokens.colors.surfaceCard,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.width(54.dp)) {
                Text(
                    text = SportsTime.clock(entry.startMs),
                    style = MaterialTheme.typography.labelMedium,
                    color = if (live) tokens.colors.accent else tokens.colors.textSecondary,
                    maxLines = 1,
                )
                Text(
                    text = entry.endLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = tokens.colors.textDisabled,
                    maxLines = 1,
                )
            }
            Spacer(Modifier.width(10.dp))
            Box(
                modifier = Modifier.size(38.dp).background(tokens.colors.surface, RoundedCornerShape(9.dp)),
                contentAlignment = Alignment.Center,
            ) {
                val logo = entry.channel?.logo
                if (!isSports && !logo.isNullOrBlank()) {
                    NuvioAsyncImage(
                        model = logo,
                        contentDescription = entry.title,
                        modifier = Modifier.fillMaxSize().padding(3.dp),
                        contentScale = ContentScale.Fit,
                    )
                } else {
                    Icon(
                        imageVector = if (isSports) Icons.Filled.SportsSoccer else Icons.Filled.LiveTv,
                        contentDescription = null,
                        tint = if (isSports) tokens.colors.accent else tokens.colors.textMuted,
                        modifier = Modifier.size(22.dp),
                    )
                }
            }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = entry.title,
                    style = MaterialTheme.typography.bodyMedium,
                    color = tokens.colors.textPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = buildString {
                        if (isSports) {
                            append(entry.subtitle)
                        } else {
                            append(entry.channel?.name.orEmpty())
                            if (entry.channelCount > 1) append(" · ${entry.channelCount} channels")
                        }
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = tokens.colors.textMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.width(8.dp))
            if (live) {
                Text(
                    text = "LIVE",
                    style = MaterialTheme.typography.labelSmall,
                    color = tokens.colors.accent,
                    fontWeight = FontWeight.SemiBold,
                )
            } else {
                Icon(
                    imageVector = if (isSports) Icons.Filled.CalendarMonth else Icons.Filled.PlayArrow,
                    contentDescription = if (isSports) "Open game" else "Open guide",
                    tint = if (isSports) tokens.colors.textMuted else tokens.colors.accent,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}
