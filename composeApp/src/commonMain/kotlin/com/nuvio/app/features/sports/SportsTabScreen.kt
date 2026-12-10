package com.nuvio.app.features.sports

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SportsSoccer
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.core.ui.NuvioAsyncImage
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.features.iptv.IptvRepository
import com.nuvio.app.features.player.PlayerLaunch

/**
 * Sports for the desktop app: our league set, today's games, teams the user
 * follows, and the channels in their own playlists that look like they are
 * showing each game.
 */
@Composable
internal fun SportsTabScreen(
    modifier: Modifier = Modifier,
    topChromePadding: Dp? = null,
    onPlay: (PlayerLaunch) -> Unit,
    onOpenLiveTv: () -> Unit,
) {
    val state by SportsRepository.uiState.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { SportsRepository.ensureLoaded() }
    val tokens = MaterialTheme.nuvio
    val today = SportsTime.todayIso()
    val days = rememberDays(today)

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(tokens.colors.background)
            .padding(top = topChromePadding ?: 24.dp)
            .padding(horizontal = 24.dp, vertical = 12.dp),
    ) {
        SportsHeader(
            loading = state.loading,
            follows = state.follows,
            followFilter = state.followFilter,
            onRefresh = SportsRepository::refresh,
            onFollowFilter = SportsRepository::filterByFollow,
            onOpenLiveTv = onOpenLiveTv,
        )
        Spacer(Modifier.height(12.dp))
        DayStrip(
            days = days,
            today = today,
            selected = state.day,
            onSelect = SportsRepository::selectDay,
        )
        Spacer(Modifier.height(10.dp))
        LeagueStrip(
            selected = state.selectedLeagueId,
            follows = state.follows,
            onSelect = SportsRepository::selectLeague,
        )
        Spacer(Modifier.height(12.dp))
        if (!state.error.isNullOrBlank()) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = tokens.colors.danger.copy(alpha = 0.16f),
            ) {
                Text(
                    text = state.error.orEmpty(),
                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                    color = tokens.colors.danger,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            Spacer(Modifier.height(10.dp))
        }
        Row(Modifier.fillMaxSize()) {
            GamesPane(
                state = state,
                modifier = Modifier.weight(1f).fillMaxHeight(),
            )
            Spacer(Modifier.width(16.dp))
            GameDetailPane(
                state = state,
                onPlay = onPlay,
                onOpenLiveTv = onOpenLiveTv,
                modifier = Modifier.width(390.dp).fillMaxHeight(),
            )
        }
    }
}

@Composable
private fun rememberDays(today: String): List<String> {
    return (0 until 7).map { offset -> SportsTime.shiftIso(today, offset - 3) }
}

@Composable
private fun SportsHeader(
    loading: Boolean,
    follows: List<SportsFollow>,
    followFilter: String?,
    onRefresh: () -> Unit,
    onFollowFilter: (String?) -> Unit,
    onOpenLiveTv: () -> Unit,
) {
    val tokens = MaterialTheme.nuvio
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = Icons.Filled.SportsSoccer,
                contentDescription = null,
                tint = tokens.colors.accent,
                modifier = Modifier.size(30.dp),
            )
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = "Sports",
                    style = MaterialTheme.typography.titleLarge,
                    color = tokens.colors.textPrimary,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = "Your leagues, scores and the channels showing each game",
                    style = MaterialTheme.typography.bodySmall,
                    color = tokens.colors.textMuted,
                )
            }
            TextButton(onClick = onOpenLiveTv) {
                Text("Live TV", color = tokens.colors.textSecondary)
            }
            if (loading) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    strokeWidth = 2.dp,
                    color = tokens.colors.accent,
                )
                Spacer(Modifier.width(8.dp))
            }
            IconButton(onClick = onRefresh, enabled = !loading) {
                Icon(
                    imageVector = Icons.Filled.Refresh,
                    contentDescription = "Refresh scores",
                    tint = tokens.colors.textMuted,
                )
            }
        }
        if (follows.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = "My sports",
                    style = MaterialTheme.typography.labelMedium,
                    color = tokens.colors.textMuted,
                )
                follows.forEach { follow ->
                    val selected = follow.teamKey == followFilter
                    Surface(
                        onClick = { onFollowFilter(follow.teamKey) },
                        shape = RoundedCornerShape(20.dp),
                        color = if (selected) tokens.colors.accent else tokens.colors.surfaceCard,
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (follow.logo.isNotBlank()) {
                                NuvioAsyncImage(
                                    model = follow.logo,
                                    contentDescription = follow.name,
                                    modifier = Modifier.size(18.dp),
                                    contentScale = ContentScale.Fit,
                                )
                                Spacer(Modifier.width(6.dp))
                            }
                            Text(
                                text = follow.abbr.ifBlank { follow.name },
                                color = if (selected) tokens.colors.onAccent else tokens.colors.textSecondary,
                                style = MaterialTheme.typography.labelMedium,
                            )
                        }
                    }
                }
            }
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
private fun LeagueStrip(
    selected: String?,
    follows: List<SportsFollow>,
    onSelect: (String?) -> Unit,
) {
    val tokens = MaterialTheme.nuvio
    val followed = follows.map { it.leagueId }.toSet()
    Row(
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        LeagueChip(
            label = "All sports",
            selected = selected == null,
            onClick = { onSelect(null) },
        )
        sportsLeagues.sortedByDescending { it.id in followed }.forEach { league ->
            LeagueChip(
                label = league.short,
                selected = selected == league.id,
                highlighted = league.id in followed,
                onClick = { onSelect(if (selected == league.id) null else league.id) },
            )
        }
    }
}

@Composable
private fun LeagueChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    highlighted: Boolean = false,
) {
    val tokens = MaterialTheme.nuvio
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(10.dp),
        color = when {
            selected -> tokens.colors.accent
            highlighted -> tokens.colors.accent.copy(alpha = 0.16f)
            else -> tokens.colors.surfaceCard
        },
    ) {
        Text(
            text = label,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
            color = when {
                selected -> tokens.colors.onAccent
                highlighted -> tokens.colors.accent
                else -> tokens.colors.textSecondary
            },
            style = MaterialTheme.typography.labelMedium,
        )
    }
}

@Composable
private fun GamesPane(state: SportsUiState, modifier: Modifier = Modifier) {
    val tokens = MaterialTheme.nuvio
    val games = state.visibleGames
    Column(modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = if (state.loading && games.isEmpty()) "Loading games…" else "${games.size} games",
                style = MaterialTheme.typography.labelMedium,
                color = tokens.colors.textMuted,
            )
            Spacer(Modifier.weight(1f))
            if (state.loading) {
                Text(
                    text = "Updating",
                    style = MaterialTheme.typography.labelSmall,
                    color = tokens.colors.accent,
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        if (games.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = if (state.loading) "Finding games…" else "No games on this day",
                        style = MaterialTheme.typography.titleMedium,
                        color = tokens.colors.textSecondary,
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "Pick another day, or follow a team to keep it close.",
                        style = MaterialTheme.typography.bodySmall,
                        color = tokens.colors.textMuted,
                    )
                }
            }
        } else {
            LazyColumn(Modifier.fillMaxSize()) {
                items(items = games, key = { "${it.league.id}|${it.id}" }) { game ->
                    GameRow(
                        game = game,
                        selected = game.id == state.selectedGameId,
                        followedTeams = state.follows,
                        onClick = { SportsRepository.selectGame(game.id) },
                    )
                }
            }
        }
    }
}

@Composable
private fun GameRow(
    game: SportsGame,
    selected: Boolean,
    followedTeams: List<SportsFollow>,
    onClick: () -> Unit,
) {
    val tokens = MaterialTheme.nuvio
    Surface(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
        shape = RoundedCornerShape(14.dp),
        color = if (selected) tokens.colors.overlaySelected else tokens.colors.surfaceCard,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.width(74.dp)) {
                Text(
                    text = game.league.short,
                    style = MaterialTheme.typography.labelSmall,
                    color = tokens.colors.accent,
                    maxLines = 1,
                )
                Text(
                    text = if (game.finished) "Final" else if (game.live) game.statusShort.ifBlank { "LIVE" } else SportsTime.clock(game.startMs),
                    style = MaterialTheme.typography.labelMedium,
                    color = if (game.live) tokens.colors.accent else tokens.colors.textMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                if (game.hasTeams) {
                    game.teams.sortedByDescending { it.home }.forEach { team ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            TeamLogo(team = team, size = 22.dp)
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = team.displayName,
                                modifier = Modifier.weight(1f),
                                style = MaterialTheme.typography.bodyMedium,
                                color = tokens.colors.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (followedTeams.any { it.teamKey == team.key }) {
                                Icon(
                                    imageVector = Icons.Filled.Star,
                                    contentDescription = null,
                                    tint = tokens.colors.accent,
                                    modifier = Modifier.size(14.dp),
                                )
                                Spacer(Modifier.width(6.dp))
                            }
                            Text(
                                text = if (game.state == "pre") team.record else team.score.ifBlank { "-" },
                                style = MaterialTheme.typography.bodyMedium,
                                color = if (team.winner) tokens.colors.textPrimary else tokens.colors.textSecondary,
                                fontWeight = if (team.winner) FontWeight.SemiBold else FontWeight.Normal,
                            )
                        }
                    }
                } else {
                    Text(
                        text = game.name,
                        style = MaterialTheme.typography.bodyMedium,
                        color = tokens.colors.textPrimary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun GameDetailPane(
    state: SportsUiState,
    onPlay: (PlayerLaunch) -> Unit,
    onOpenLiveTv: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val tokens = MaterialTheme.nuvio
    val game = state.selectedGame
    Surface(modifier = modifier, shape = RoundedCornerShape(18.dp), color = tokens.colors.surfaceCard) {
        if (game == null) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    text = "Pick a game to see the channels showing it.",
                    modifier = Modifier.padding(24.dp),
                    style = MaterialTheme.typography.bodyMedium,
                    color = tokens.colors.textMuted,
                )
            }
            return@Surface
        }
        val iptvState by IptvRepository.uiState.collectAsStateWithLifecycle()
        val hits = androidx.compose.runtime.remember(
            game.id,
            iptvState.channels,
            iptvState.programmes,
            iptvState.hiddenChannels,
            iptvState.hiddenGroups,
        ) { SportsRepository.channelsFor(game) }
        Column(Modifier.fillMaxSize().padding(18.dp)) {
            Text(
                text = game.league.name,
                style = MaterialTheme.typography.labelMedium,
                color = tokens.colors.accent,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = game.name,
                style = MaterialTheme.typography.titleMedium,
                color = tokens.colors.textPrimary,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = gameStatusLine(game),
                style = MaterialTheme.typography.bodySmall,
                color = if (game.live) tokens.colors.accent else tokens.colors.textMuted,
            )
            if (game.broadcasts.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "TV: ${game.broadcasts}",
                    style = MaterialTheme.typography.labelSmall,
                    color = tokens.colors.textDisabled,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (game.hasTeams) {
                Spacer(Modifier.height(14.dp))
                game.teams.sortedByDescending { it.home }.forEach { team ->
                    val following = state.follows.any { it.teamKey == team.key }
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        TeamLogo(team = team, size = 34.dp)
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = team.name,
                                style = MaterialTheme.typography.bodyMedium,
                                color = tokens.colors.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (team.record.isNotBlank()) {
                                Text(
                                    text = team.record,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = tokens.colors.textMuted,
                                )
                            }
                        }
                        TextButton(onClick = { SportsRepository.toggleFollow(game, team) }) {
                            Icon(
                                imageVector = Icons.Filled.Star,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                                tint = if (following) tokens.colors.accent else tokens.colors.textDisabled,
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = if (following) "Following" else "Follow",
                                color = if (following) tokens.colors.accent else tokens.colors.textMuted,
                                style = MaterialTheme.typography.labelMedium,
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            Text(
                text = "Channels showing this game",
                style = MaterialTheme.typography.labelMedium,
                color = tokens.colors.textSecondary,
            )
            Spacer(Modifier.height(6.dp))
            if (hits.isEmpty()) {
                Text(
                    text = if (iptvState.channels.isEmpty()) {
                        "Add an IPTV source in Live TV to watch games from your own channels."
                    } else {
                        "No channel in your playlists mentions these teams. Open Live TV and search by team name."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = tokens.colors.textMuted,
                )
                Spacer(Modifier.height(10.dp))
                OutlinedButton(onClick = onOpenLiveTv) { Text("Open Live TV") }
            } else {
                LazyColumn(Modifier.fillMaxSize()) {
                    items(items = hits, key = { it.channel.key }) { hit ->
                        ChannelHitRow(hit = hit, onPlay = onPlay)
                    }
                }
            }
        }
    }
}

@Composable
private fun ChannelHitRow(hit: SportsChannelHit, onPlay: (PlayerLaunch) -> Unit) {
    val tokens = MaterialTheme.nuvio
    val launch = IptvRepository.channelLaunch(hit.channel)
    Surface(
        onClick = {
            if (launch != null) {
                IptvRepository.markRecent(hit.channel)
                onPlay(launch)
            }
        },
        modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
        shape = RoundedCornerShape(12.dp),
        color = tokens.colors.surfaceElevated,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier.size(34.dp).background(tokens.colors.surface, RoundedCornerShape(8.dp)),
                contentAlignment = Alignment.Center,
            ) {
                if (!hit.channel.logo.isNullOrBlank()) {
                    NuvioAsyncImage(
                        model = hit.channel.logo,
                        contentDescription = hit.channel.name,
                        modifier = Modifier.fillMaxSize().padding(3.dp),
                        contentScale = ContentScale.Fit,
                    )
                } else {
                    Text(
                        text = hit.channel.name.take(1).uppercase(),
                        style = MaterialTheme.typography.labelMedium,
                        color = tokens.colors.textMuted,
                    )
                }
            }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = hit.channel.name,
                    style = MaterialTheme.typography.bodySmall,
                    color = tokens.colors.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "${hit.reason} · ${hit.channel.playlistName}",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (hit.strong) tokens.colors.accent else tokens.colors.textMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Icon(
                imageVector = Icons.Filled.PlayArrow,
                contentDescription = "Watch",
                tint = if (launch != null) tokens.colors.accent else tokens.colors.textDisabled,
            )
        }
    }
}

@Composable
private fun TeamLogo(team: SportsTeam, size: Dp) {
    val tokens = MaterialTheme.nuvio
    Box(
        modifier = Modifier.size(size).background(tokens.colors.surface, RoundedCornerShape(6.dp)),
        contentAlignment = Alignment.Center,
    ) {
        if (team.logo.isNotBlank()) {
            NuvioAsyncImage(
                model = team.logo,
                contentDescription = team.name,
                modifier = Modifier.fillMaxSize().padding(2.dp),
                contentScale = ContentScale.Fit,
            )
        } else {
            Text(
                text = team.abbr.take(3),
                style = MaterialTheme.typography.labelSmall,
                color = tokens.colors.textMuted,
            )
        }
    }
}

private fun gameStatusLine(game: SportsGame): String = when {
    game.live -> "LIVE · ${game.statusDetail.ifBlank { game.statusShort }}"
    game.finished -> "Final · ${game.statusDetail}"
    else -> "${SportsTime.dayLabel(SportsTime.isoOf(game.startMs))} · ${SportsTime.clock(game.startMs)}"
}
