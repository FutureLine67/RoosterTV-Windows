package com.nuvio.app.features.sports

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SportsSoccer
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.core.ui.NuvioAsyncImage
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.features.iptv.IptvChannel
import com.nuvio.app.features.iptv.IptvRepository
import com.nuvio.app.features.iptv.IptvUiState
import com.nuvio.app.features.player.PlayerLaunch
import kotlinx.coroutines.delay

/**
 * Sports as a score board: mode pills, a day strip, sport filters, coloured result cards
 * and a game panel with the user's own IPTV channels. The games come from the existing
 * [SportsRepository]; the channels come from the account's IPTV sources.
 */
@Composable
internal fun SportsDashboardScreen(
    modifier: Modifier = Modifier,
    topChromePadding: Dp? = null,
    onPlay: (PlayerLaunch) -> Unit,
    onOpenLiveTv: () -> Unit,
) {
    val state by SportsRepository.uiState.collectAsStateWithLifecycle()
    val iptvState by IptvRepository.uiState.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) {
        SportsRepository.ensureLoaded()
        IptvRepository.ensureLoaded()
    }
    SportsDashboardBody(
        state = state,
        iptvState = iptvState,
        modifier = modifier,
        topChromePadding = topChromePadding,
        onPlay = onPlay,
        onOpenLiveTv = onOpenLiveTv,
    )
}

@Composable
internal fun SportsDashboardBody(
    state: SportsUiState,
    iptvState: IptvUiState,
    modifier: Modifier = Modifier,
    topChromePadding: Dp? = null,
    onPlay: (PlayerLaunch) -> Unit,
    onOpenLiveTv: () -> Unit,
) {
    var pickerTarget by remember { mutableStateOf<SportsGame?>(null) }
    var manageFollows by remember { mutableStateOf(false) }
    var editLeagues by remember { mutableStateOf(false) }
    var hideScores by remember { mutableStateOf(false) }
    var clock by remember { mutableStateOf(SportsTime.clock(SportsTime.nowMs())) }
    LaunchedEffect(Unit) {
        while (true) {
            clock = SportsTime.clock(SportsTime.nowMs())
            delay(30_000L)
        }
    }
    val tokens = MaterialTheme.nuvio
    val today = SportsTime.todayIso()
    val days = remember(today) { (0 until 7).map { offset -> SportsTime.shiftIso(today, offset - 3) } }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(tokens.colors.background)
            .padding(top = topChromePadding ?: 24.dp)
            .padding(horizontal = 24.dp, vertical = 12.dp),
    ) {
        SportsTopBar(
            state = state,
            clock = clock,
            hideScores = hideScores,
            onToggleScores = { hideScores = !hideScores },
            onRefresh = SportsRepository::refresh,
        )
        Spacer(Modifier.height(12.dp))
        DaySelector(
            days = days,
            today = today,
            selected = state.day,
            onSelect = SportsRepository::selectDay,
        )
        Spacer(Modifier.height(8.dp))
        SportSelector(
            selected = state.selectedSport,
            onSelect = SportsRepository::selectSport,
        )
        Spacer(Modifier.height(4.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "Showing ${countLabel(state.visibleLeagues.size, "league")}",
                style = MaterialTheme.typography.labelMedium,
                color = tokens.colors.textMuted,
            )
            Spacer(Modifier.weight(1f))
            TextButton(onClick = { manageFollows = true }) {
                Text("Manage follows", color = tokens.colors.textSecondary)
            }
            TextButton(onClick = { editLeagues = true }) {
                Text("Edit League List", color = tokens.colors.textSecondary)
            }
        }
        if (!state.error.isNullOrBlank()) {
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = tokens.colors.danger.copy(alpha = 0.14f),
            ) {
                Text(
                    text = state.error.orEmpty(),
                    modifier = Modifier.fillMaxWidth().padding(10.dp),
                    color = tokens.colors.danger,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            Spacer(Modifier.height(8.dp))
        }
        Row(Modifier.fillMaxSize()) {
            when (state.mode) {
                SportsViewMode.TABLES -> SportsTablesPane(
                    state = state,
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                )
                SportsViewMode.LEAGUE_NETWORKS -> SportsNetworksPane(
                    state = state,
                    onShowGames = { leagueId ->
                        SportsRepository.selectLeague(leagueId)
                        SportsRepository.selectMode(SportsViewMode.ALL_EVENTS)
                    },
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                )
                else -> SportsResultsPane(
                    state = state,
                    hideScores = hideScores,
                    onSelect = SportsRepository::selectGame,
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                )
            }
            Spacer(Modifier.width(14.dp))
            SportsGamePanel(
                state = state,
                iptvState = iptvState,
                hideScores = hideScores,
                onPlay = onPlay,
                onOpenLiveTv = onOpenLiveTv,
                onSetChannel = { pickerTarget = it },
                modifier = Modifier.width(382.dp).fillMaxHeight(),
            )
        }
    }

    if (manageFollows) {
        FollowPickerDialog(
            follows = state.follows,
            games = state.games,
            onToggle = SportsRepository::toggleFollow,
            onUnfollow = SportsRepository::unfollow,
            onDismiss = { manageFollows = false },
        )
    }

    if (editLeagues) {
        LeagueListDialog(
            hiddenLeagues = state.hiddenLeagues,
            onToggle = SportsRepository::toggleLeagueVisibility,
            onShowAll = SportsRepository::showAllLeagues,
            onDismiss = { editLeagues = false },
        )
    }

    pickerTarget?.let { game ->
        SportsChannelPicker(
            game = game,
            iptvState = iptvState,
            onDismiss = { pickerTarget = null },
            onPick = { channel ->
                SportsRepository.setManualPick(game, channel)
                pickerTarget = null
            },
        )
    }
}

@Composable
private fun SportsTopBar(
    state: SportsUiState,
    clock: String,
    hideScores: Boolean,
    onToggleScores: () -> Unit,
    onRefresh: () -> Unit,
) {
    val tokens = MaterialTheme.nuvio
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = Icons.Filled.SportsSoccer,
            contentDescription = null,
            tint = tokens.colors.accent,
            modifier = Modifier.size(26.dp),
        )
        Spacer(Modifier.width(10.dp))
        Column(Modifier.width(150.dp)) {
            Text(
                text = "Sports",
                style = MaterialTheme.typography.titleLarge,
                color = tokens.colors.textPrimary,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = countLabel(state.visibleGames.size, "game"),
                style = MaterialTheme.typography.labelSmall,
                color = tokens.colors.textMuted,
            )
        }
        Spacer(Modifier.weight(1f))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            SportsModePill(
                label = "My Sports",
                selected = state.mode == SportsViewMode.MY_SPORTS,
                onClick = { SportsRepository.selectMode(SportsViewMode.MY_SPORTS) },
            )
            SportsModePill(
                label = "All Events",
                selected = state.mode == SportsViewMode.ALL_EVENTS,
                onClick = { SportsRepository.selectMode(SportsViewMode.ALL_EVENTS) },
            )
            SportsModePill(
                label = "Tables",
                selected = state.mode == SportsViewMode.TABLES,
                onClick = { SportsRepository.selectMode(SportsViewMode.TABLES) },
            )
            SportsModePill(
                label = "League Networks",
                selected = state.mode == SportsViewMode.LEAGUE_NETWORKS,
                onClick = { SportsRepository.selectMode(SportsViewMode.LEAGUE_NETWORKS) },
            )
        }
        Spacer(Modifier.width(10.dp))
        IconButton(onClick = onToggleScores) {
            Icon(
                imageVector = if (hideScores) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                contentDescription = if (hideScores) "Show scores" else "Hide scores",
                tint = tokens.colors.textMuted,
            )
        }
        if (state.loading) {
            CircularProgressIndicator(
                modifier = Modifier.size(16.dp),
                strokeWidth = 2.dp,
                color = tokens.colors.accent,
            )
            Spacer(Modifier.width(6.dp))
        }
        IconButton(onClick = onRefresh, enabled = !state.loading) {
            Icon(Icons.Filled.Refresh, contentDescription = "Refresh scores", tint = tokens.colors.textMuted)
        }
        Text(
            text = clock,
            style = MaterialTheme.typography.titleMedium,
            color = tokens.colors.textPrimary,
        )
    }
}

@Composable
private fun SportsModePill(label: String, selected: Boolean, onClick: () -> Unit) {
    val tokens = MaterialTheme.nuvio
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(20.dp),
        color = if (selected) tokens.colors.surfaceElevated else tokens.colors.surfaceCard,
        border = if (selected) BorderStroke(1.dp, tokens.colors.borderSubtle) else null,
    ) {
        Text(
            text = label,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
            color = if (selected) tokens.colors.textPrimary else tokens.colors.textSecondary,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
        )
    }
}

@Composable
private fun DaySelector(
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
                shape = RoundedCornerShape(18.dp),
                color = if (isSelected) tokens.colors.surfaceElevated else Color.Transparent,
            ) {
                Text(
                    text = relativeDayLabel(day, today, SportsTime.shiftIso),
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                    color = if (isSelected) tokens.colors.textPrimary else tokens.colors.textMuted,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                )
            }
        }
    }
}

@Composable
private fun SportSelector(
    selected: String?,
    onSelect: (String?) -> Unit,
) {
    val tokens = MaterialTheme.nuvio
    val sports = remember {
        listOf(
            "Basketball",
            "Hockey",
            "American football",
            "Football",
            "Baseball",
            "Wrestling",
            "Tennis",
            "Golf",
            "Fighting",
            "Racing",
            "Cricket",
            "Rugby",
        )
    }
    Row(
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SportChip(
            label = "All",
            selected = selected == null,
            onClick = { onSelect(null) },
        )
        sports.forEach { sport ->
            SportChip(
                label = when (sport) {
                    "American football" -> "Football (US)"
                    else -> sport
                },
                selected = selected == sport,
                onClick = { onSelect(sport) },
            )
        }
    }
}

@Composable
private fun SportChip(label: String, selected: Boolean, onClick: () -> Unit) {
    val tokens = MaterialTheme.nuvio
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(18.dp),
        color = if (selected) tokens.colors.surfaceElevated else tokens.colors.surfaceCard,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier
                    .size(7.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(if (selected) tokens.colors.accent else tokens.colors.textMuted),
            )
            Spacer(Modifier.width(7.dp))
            Text(
                text = label,
                color = if (selected) tokens.colors.textPrimary else tokens.colors.textSecondary,
                style = MaterialTheme.typography.labelMedium,
            )
        }
    }
}

@Composable
private fun SportsResultsPane(
    state: SportsUiState,
    hideScores: Boolean,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val tokens = MaterialTheme.nuvio
    val games = state.visibleGames
    Column(modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "RESULTS",
                style = MaterialTheme.typography.labelMedium,
                color = tokens.colors.textMuted,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(Modifier.weight(1f))
            Text(
                text = countLabel(games.size, "game"),
                style = MaterialTheme.typography.labelSmall,
                color = tokens.colors.textMuted,
            )
        }
        Spacer(Modifier.height(8.dp))
        if (games.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = when {
                            state.loading -> "Finding games…"
                            state.mode == SportsViewMode.MY_SPORTS -> "Your teams have no games here"
                            else -> "No games on this day"
                        },
                        style = MaterialTheme.typography.titleMedium,
                        color = tokens.colors.textSecondary,
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = if (state.mode == SportsViewMode.MY_SPORTS) {
                            "Open a game and follow a team to fill My Sports."
                        } else {
                            "Pick another day or sport."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = tokens.colors.textMuted,
                    )
                }
            }
        } else {
            LazyColumn(Modifier.fillMaxSize()) {
                items(items = games, key = { it.matchKey }) { game ->
                    SportsScoreCard(
                        game = game,
                        selected = game.id == state.selectedGame?.id,
                        hideScores = hideScores,
                        onClick = { onSelect(game.id) },
                    )
                }
            }
        }
    }
}

@Composable
private fun SportsScoreCard(
    game: SportsGame,
    selected: Boolean,
    hideScores: Boolean,
    onClick: () -> Unit,
) {
    val tokens = MaterialTheme.nuvio
    Surface(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        shape = RoundedCornerShape(14.dp),
        color = tokens.colors.surfaceCard,
        border = if (selected) BorderStroke(1.dp, tokens.colors.accent) else null,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().height(96.dp).padding(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(
                modifier = Modifier.width(50.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(tokens.colors.surfaceElevated),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = game.league.short.take(3),
                        style = MaterialTheme.typography.labelSmall,
                        color = tokens.colors.accent,
                        fontWeight = FontWeight.Bold,
                    )
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    text = when {
                        game.live -> "LIVE"
                        game.finished -> "FINAL"
                        else -> SportsTime.clock(game.startMs)
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = if (game.live) tokens.colors.accent else tokens.colors.textMuted,
                    maxLines = 1,
                )
            }
            Spacer(Modifier.width(8.dp))
            Column(Modifier.weight(1f)) {
                if (game.hasTeams) {
                    game.teams.sortedByDescending { it.home }.forEach { team ->
                        TeamScoreRow(
                            team = team,
                            showScore = !hideScores && game.state != "pre",
                            winner = team.winner,
                        )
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
            Spacer(Modifier.width(8.dp))
            Text(
                text = when {
                    game.live -> game.statusShort.ifBlank { "LIVE" }
                    game.finished -> "FINAL"
                    else -> SportsTime.clock(game.startMs)
                },
                style = MaterialTheme.typography.labelSmall,
                color = if (game.live) tokens.colors.accent else tokens.colors.textMuted,
                modifier = Modifier.width(48.dp),
                maxLines = 2,
            )
        }
    }
}

@Composable
private fun TeamScoreRow(
    team: SportsTeam,
    showScore: Boolean,
    winner: Boolean,
) {
    val tokens = MaterialTheme.nuvio
    val color = teamColor(team)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(38.dp)
            .clip(RoundedCornerShape(6.dp))
            .background(
                Brush.horizontalGradient(
                    listOf(color.copy(alpha = 0.30f), color.copy(alpha = 0.04f), Color.Transparent),
                ),
            )
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TeamLogo(team = team, size = 25.dp)
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = team.displayName,
                style = MaterialTheme.typography.bodyMedium,
                color = tokens.colors.textPrimary,
                fontWeight = if (winner) FontWeight.SemiBold else FontWeight.Normal,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (team.record.isNotBlank()) {
                Text(
                    text = team.record,
                    style = MaterialTheme.typography.labelSmall,
                    color = tokens.colors.textMuted,
                    maxLines = 1,
                )
            }
        }
        Text(
            text = when {
                !showScore -> "–"
                team.score.isBlank() -> "-"
                else -> team.score
            },
            style = MaterialTheme.typography.titleMedium,
            color = if (winner) tokens.colors.textPrimary else tokens.colors.textSecondary,
            fontWeight = if (winner) FontWeight.SemiBold else FontWeight.Normal,
        )
    }
}

@Composable
private fun SportsGamePanel(
    state: SportsUiState,
    iptvState: IptvUiState,
    hideScores: Boolean,
    onPlay: (PlayerLaunch) -> Unit,
    onOpenLiveTv: () -> Unit,
    onSetChannel: (SportsGame) -> Unit,
    modifier: Modifier = Modifier,
) {
    val tokens = MaterialTheme.nuvio
    val game = state.selectedGame
    Surface(modifier = modifier, shape = RoundedCornerShape(18.dp), color = tokens.colors.surfaceCard) {
        if (game == null) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    text = "Pick a game to see the score and the channels showing it.",
                    modifier = Modifier.padding(24.dp),
                    style = MaterialTheme.typography.bodyMedium,
                    color = tokens.colors.textMuted,
                )
            }
            return@Surface
        }
        val hits = remember(
            game.matchKey,
            iptvState.channels,
            iptvState.programmes,
            iptvState.hiddenChannels,
            iptvState.hiddenGroups,
            state.picks,
            state.matchVersion,
        ) { SportsRepository.channelsFor(game) }
        val pick = state.picks[game.matchKey]
        Column(Modifier.fillMaxSize().padding(14.dp)) {
            val topColor = teamColor(game.home ?: game.away)
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = Color.Transparent,
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            Brush.verticalGradient(
                                listOf(topColor.copy(alpha = 0.40f), tokens.colors.surfaceElevated),
                            ),
                            RoundedCornerShape(14.dp),
                        )
                        .padding(14.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = game.league.name,
                            style = MaterialTheme.typography.labelMedium,
                            color = tokens.colors.accent,
                            modifier = Modifier.weight(1f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = if (game.live) "LIVE" else SportsTime.clock(game.startMs),
                            style = MaterialTheme.typography.labelMedium,
                            color = if (game.live) tokens.colors.accent else tokens.colors.textSecondary,
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = game.name,
                        style = MaterialTheme.typography.titleMedium,
                        color = tokens.colors.textPrimary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(10.dp))
                    game.teams.sortedByDescending { it.home }.forEach { team ->
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            TeamLogo(team = team, size = 28.dp)
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = team.name,
                                style = MaterialTheme.typography.bodyMedium,
                                color = tokens.colors.textPrimary,
                                modifier = Modifier.weight(1f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = if (hideScores) "–" else team.score.ifBlank { "-" },
                                style = MaterialTheme.typography.titleMedium,
                                color = tokens.colors.textPrimary,
                            )
                            val following = state.follows.any { it.teamKey == team.key }
                            IconButton(
                                onClick = { SportsRepository.toggleFollow(game, team) },
                                modifier = Modifier.size(28.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Star,
                                    contentDescription = if (following) {
                                        "Unfollow ${team.displayName}"
                                    } else {
                                        "Follow ${team.displayName}"
                                    },
                                    tint = if (following) tokens.colors.accent else tokens.colors.textMuted,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = tokens.colors.surfaceElevated,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(Modifier.padding(10.dp)) {
                    Text(
                        text = "Latest scoring",
                        style = MaterialTheme.typography.labelSmall,
                        color = tokens.colors.textMuted,
                    )
                    Spacer(Modifier.height(3.dp))
                    Text(
                        text = latestScoringText(game),
                        style = MaterialTheme.typography.bodySmall,
                        color = tokens.colors.textSecondary,
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "Watching on",
                    style = MaterialTheme.typography.labelMedium,
                    color = tokens.colors.textSecondary,
                )
                Spacer(Modifier.weight(1f))
                TextButton(onClick = { onSetChannel(game) }) {
                    Text("Set channel", style = MaterialTheme.typography.labelSmall)
                }
            }
            val first = hits.firstOrNull()
            if (first == null) {
                Text(
                    text = if (iptvState.channels.isEmpty()) {
                        "Add an IPTV source in Live TV to watch from your own playlists."
                    } else {
                        "No channel in your guide mentions these teams."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = tokens.colors.textMuted,
                )
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = onOpenLiveTv) { Text("Open Live TV") }
                    TextButton(onClick = { onSetChannel(game) }) { Text("Pick a channel") }
                }
            } else {
                Text(
                    text = "${first.channel.name} · ${first.channel.playlistName}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = tokens.colors.textPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (pick != null) {
                    Text(
                        text = "Your pick: ${pick.channelName}",
                        style = MaterialTheme.typography.labelSmall,
                        color = tokens.colors.accent,
                    )
                }
                Spacer(Modifier.height(6.dp))
                val launch = IptvRepository.channelLaunch(first.channel)
                Button(
                    onClick = {
                        if (launch != null) {
                            IptvRepository.markRecent(first.channel)
                            onPlay(launch)
                        }
                    },
                    enabled = launch != null,
                ) {
                    Icon(Icons.Filled.PlayArrow, contentDescription = null)
                    Spacer(Modifier.width(5.dp))
                    Text("Watch")
                }
                Spacer(Modifier.height(6.dp))
                LazyColumn(Modifier.fillMaxSize()) {
                    items(items = hits.drop(1), key = { it.channel.key }) { hit ->
                        SportsChannelRow(hit = hit, onPlay = onPlay)
                    }
                }
            }
        }
    }
}

@Composable
private fun SportsChannelRow(hit: SportsChannelHit, onPlay: (PlayerLaunch) -> Unit) {
    val tokens = MaterialTheme.nuvio
    val launch = IptvRepository.channelLaunch(hit.channel)
    Surface(
        onClick = {
            if (launch != null) {
                IptvRepository.markRecent(hit.channel)
                onPlay(launch)
            }
        },
        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
        shape = RoundedCornerShape(9.dp),
        color = tokens.colors.surfaceElevated,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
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
                    color = tokens.colors.textMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Icon(Icons.Filled.PlayArrow, contentDescription = "Watch", tint = tokens.colors.accent)
        }
    }
}

@Composable
private fun SportsTablesPane(state: SportsUiState, modifier: Modifier = Modifier) {
    val tokens = MaterialTheme.nuvio
    val leagues = state.visibleLeagues
    Column(modifier) {
        Text(
            text = "TABLES",
            style = MaterialTheme.typography.labelMedium,
            color = tokens.colors.textMuted,
            fontWeight = FontWeight.SemiBold,
        )
        Text(
            text = "Records from the games on this day",
            style = MaterialTheme.typography.labelSmall,
            color = tokens.colors.textDisabled,
        )
        Spacer(Modifier.height(8.dp))
        if (leagues.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("No team records on this day.", color = tokens.colors.textMuted)
            }
        } else {
            LazyColumn(Modifier.fillMaxSize()) {
                items(leagues, key = { it.id }) { league ->
                    LeagueTableCard(league = league, games = state.games.filter { it.league.id == league.id })
                }
            }
        }
    }
}

@Composable
private fun LeagueTableCard(league: SportsLeague, games: List<SportsGame>) {
    val tokens = MaterialTheme.nuvio
    val teams = remember(games) {
        games.flatMap { it.teams }.distinctBy { it.key }
    }
    Surface(
        modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
        shape = RoundedCornerShape(12.dp),
        color = tokens.colors.surfaceCard,
    ) {
        Column(Modifier.padding(10.dp)) {
            Text(
                text = league.name,
                style = MaterialTheme.typography.labelMedium,
                color = tokens.colors.accent,
            )
            Spacer(Modifier.height(4.dp))
            teams.forEach { team ->
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TeamLogo(team = team, size = 20.dp)
                    Spacer(Modifier.width(7.dp))
                    Text(
                        text = team.name,
                        style = MaterialTheme.typography.bodySmall,
                        color = tokens.colors.textPrimary,
                        modifier = Modifier.weight(1f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = team.record.ifBlank { "-" },
                        style = MaterialTheme.typography.labelSmall,
                        color = tokens.colors.textMuted,
                    )
                }
            }
        }
    }
}

@Composable
private fun SportsNetworksPane(
    state: SportsUiState,
    onShowGames: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val tokens = MaterialTheme.nuvio
    val leagues = state.visibleLeagues
    Column(modifier) {
        Text(
            text = "LEAGUE NETWORKS",
            style = MaterialTheme.typography.labelMedium,
            color = tokens.colors.textMuted,
            fontWeight = FontWeight.SemiBold,
        )
        Text(
            text = "Leagues with games on this day",
            style = MaterialTheme.typography.labelSmall,
            color = tokens.colors.textDisabled,
        )
        Spacer(Modifier.height(8.dp))
        if (leagues.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("No leagues on this day.", color = tokens.colors.textMuted)
            }
        } else {
            LazyColumn(Modifier.fillMaxSize()) {
                items(leagues, key = { it.id }) { league ->
                    val count = state.games.count { it.league.id == league.id }
                    Surface(
                        onClick = { onShowGames(league.id) },
                        modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
                        shape = RoundedCornerShape(10.dp),
                        color = tokens.colors.surfaceCard,
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = league.short,
                                style = MaterialTheme.typography.labelMedium,
                                color = tokens.colors.accent,
                                modifier = Modifier.width(72.dp),
                            )
                            Column(Modifier.weight(1f)) {
                                Text(
                                    text = league.name,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = tokens.colors.textPrimary,
                                )
                                Text(
                                    text = league.sport,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = tokens.colors.textMuted,
                                )
                            }
                            Text(
                                text = countLabel(count, "game"),
                                style = MaterialTheme.typography.labelSmall,
                                color = tokens.colors.textMuted,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SportsChannelPicker(
    game: SportsGame,
    iptvState: IptvUiState,
    onDismiss: () -> Unit,
    onPick: (IptvChannel) -> Unit,
) {
    val tokens = MaterialTheme.nuvio
    var query by remember { mutableStateOf("") }
    val channels = remember(query, iptvState.channels) {
        iptvState.channels.filterNot { channel ->
            channel.key in iptvState.hiddenChannels || channel.groupId in iptvState.hiddenGroups
        }.filter { channel ->
            query.isBlank() ||
                channel.name.contains(query, ignoreCase = true) ||
                channel.groupName.contains(query, ignoreCase = true)
        }.sortedWith(compareBy({ it.groupName.lowercase() }, { it.name.lowercase() })).take(400)
    }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            modifier = Modifier.width(560.dp).heightIn(max = 620.dp),
            shape = RoundedCornerShape(18.dp),
            color = tokens.colors.surface,
        ) {
            Column(Modifier.padding(18.dp)) {
                Text(
                    text = "Pick the channel for this game",
                    style = MaterialTheme.typography.titleMedium,
                    color = tokens.colors.textPrimary,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = game.name,
                    style = MaterialTheme.typography.bodySmall,
                    color = tokens.colors.textMuted,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    singleLine = true,
                    placeholder = { Text("Search channels or groups") },
                    leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                LazyColumn(Modifier.fillMaxWidth().heightIn(max = 430.dp)) {
                    items(items = channels, key = { it.key }) { channel ->
                        Surface(
                            onClick = { onPick(channel) },
                            modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                            shape = RoundedCornerShape(9.dp),
                            color = tokens.colors.surfaceCard,
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        text = channel.name,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = tokens.colors.textPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = "${channel.groupName} · ${channel.playlistName}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = tokens.colors.textMuted,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = onDismiss) { Text("Cancel") }
                }
            }
        }
    }
}

@Composable
private fun LeagueListDialog(
    hiddenLeagues: Set<String>,
    onToggle: (String) -> Unit,
    onShowAll: () -> Unit,
    onDismiss: () -> Unit,
) {
    val tokens = MaterialTheme.nuvio
    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = tokens.colors.surfaceElevated,
            modifier = Modifier.width(460.dp).heightIn(max = 580.dp),
        ) {
            Column(Modifier.padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = "Edit League List",
                            style = MaterialTheme.typography.titleMedium,
                            color = tokens.colors.textPrimary,
                        )
                        Text(
                            text = "${sportsLeagues.size - hiddenLeagues.size} of ${sportsLeagues.size} leagues shown",
                            style = MaterialTheme.typography.labelSmall,
                            color = tokens.colors.textMuted,
                        )
                    }
                    if (hiddenLeagues.isNotEmpty()) {
                        TextButton(onClick = onShowAll) { Text("Show all") }
                    }
                }
                Spacer(Modifier.height(8.dp))
                LazyColumn(Modifier.fillMaxWidth().heightIn(max = 430.dp)) {
                    items(items = sportsLeagues, key = { it.id }) { league ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { onToggle(league.id) }
                                .padding(horizontal = 4.dp, vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(
                                checked = league.id !in hiddenLeagues,
                                onCheckedChange = null,
                            )
                            Spacer(Modifier.width(6.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    text = league.name,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = tokens.colors.textPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = league.sport,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = tokens.colors.textMuted,
                                )
                            }
                        }
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = onDismiss) { Text("Done") }
                }
            }
        }
    }
}

@Composable
private fun TeamLogo(team: SportsTeam, size: Dp) {
    val tokens = MaterialTheme.nuvio
    Box(
        modifier = Modifier
            .size(size)
            .clip(RoundedCornerShape(5.dp))
            .background(tokens.colors.surface, RoundedCornerShape(5.dp)),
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
                text = team.abbr.take(2),
                style = MaterialTheme.typography.labelSmall,
                color = tokens.colors.textMuted,
            )
        }
    }
}

@Composable
private fun teamColor(team: SportsTeam?): Color {
    val fallback = MaterialTheme.nuvio.colors.accent
    return team?.color?.let { value -> runCatching { Color(value) }.getOrDefault(fallback) } ?: fallback
}

private data class FollowCandidate(
    val game: SportsGame,
    val team: SportsTeam,
)

@Composable
private fun FollowPickerDialog(
    follows: List<SportsFollow>,
    games: List<SportsGame>,
    onToggle: (SportsGame, SportsTeam) -> Unit,
    onUnfollow: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val tokens = MaterialTheme.nuvio
    var query by remember { mutableStateOf("") }
    var sport by remember { mutableStateOf<String?>(null) }
    val candidates = remember(games) {
        games.flatMap { game -> game.teams.map { team -> FollowCandidate(game, team) } }
            .distinctBy { it.team.key }
    }
    val sports = remember(candidates) {
        candidates.map { it.game.league.sport }.distinct().sorted()
    }
    val followedKeys = follows.map { it.teamKey }.toSet()
    val filtered = candidates
        .filter { sport == null || it.game.league.sport == sport }
        .filter { candidate ->
            query.isBlank() ||
                candidate.team.name.contains(query, ignoreCase = true) ||
                candidate.team.abbr.contains(query, ignoreCase = true) ||
                candidate.game.league.name.contains(query, ignoreCase = true)
        }
        .sortedWith(compareBy({ it.team.key !in followedKeys }, { it.team.name.lowercase() }))

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            modifier = Modifier.width(620.dp).heightIn(max = 700.dp),
            shape = RoundedCornerShape(16.dp),
            color = tokens.colors.surfaceElevated,
        ) {
            Column(Modifier.padding(18.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = "Follow teams",
                            style = MaterialTheme.typography.titleMedium,
                            color = tokens.colors.textPrimary,
                        )
                        Text(
                            text = "Followed teams fill My Sports and the Calendar following filter. They save in your account and load on other signed-in devices.",
                            style = MaterialTheme.typography.labelSmall,
                            color = tokens.colors.textMuted,
                        )
                    }
                    TextButton(onClick = onDismiss) { Text("Done") }
                }
                if (follows.isNotEmpty()) {
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = "Following",
                        style = MaterialTheme.typography.labelMedium,
                        color = tokens.colors.textMuted,
                    )
                    Spacer(Modifier.height(5.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        follows.forEach { follow ->
                            Surface(
                                shape = RoundedCornerShape(18.dp),
                                color = tokens.colors.surfaceCard,
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        text = follow.name,
                                        modifier = Modifier.padding(start = 10.dp, top = 5.dp, bottom = 5.dp),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = tokens.colors.textPrimary,
                                        maxLines = 1,
                                    )
                                    TextButton(
                                        onClick = { onUnfollow(follow.teamKey) },
                                        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 7.dp),
                                    ) {
                                        Text("×", color = tokens.colors.textMuted)
                                    }
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    singleLine = true,
                    placeholder = { Text("Search teams or leagues") },
                    leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    FollowSportChip(
                        label = "All sports",
                        selected = sport == null,
                        onClick = { sport = null },
                    )
                    sports.forEach { name ->
                        FollowSportChip(
                            label = name,
                            selected = sport == name,
                            onClick = { sport = if (sport == name) null else name },
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))
                Text(
                    text = countLabel(filtered.size, "team"),
                    style = MaterialTheme.typography.labelSmall,
                    color = tokens.colors.textMuted,
                )
                Spacer(Modifier.height(5.dp))
                if (filtered.isEmpty()) {
                    Box(Modifier.fillMaxWidth().height(150.dp), contentAlignment = Alignment.Center) {
                        Text(
                            text = "No teams in this day's games. Pick another day, or remove a follow above.",
                            style = MaterialTheme.typography.bodySmall,
                            color = tokens.colors.textMuted,
                        )
                    }
                } else {
                    LazyColumn(Modifier.fillMaxWidth().heightIn(max = 330.dp)) {
                        items(items = filtered, key = { it.team.key }) { candidate ->
                            val following = candidate.team.key in followedKeys
                            val subtitle = listOf(candidate.game.league.name, candidate.team.record)
                                .filter { it.isNotBlank() }
                                .joinToString(" · ")
                            Surface(
                                onClick = { onToggle(candidate.game, candidate.team) },
                                modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                                shape = RoundedCornerShape(9.dp),
                                color = if (following) tokens.colors.overlaySelected else tokens.colors.surfaceCard,
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(9.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    TeamLogo(team = candidate.team, size = 28.dp)
                                    Spacer(Modifier.width(9.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text(
                                            text = candidate.team.name,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = tokens.colors.textPrimary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            text = subtitle,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = tokens.colors.textMuted,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    Text(
                                        text = if (following) "Following" else "Follow",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (following) tokens.colors.accent else tokens.colors.textSecondary,
                                    )
                                    Spacer(Modifier.width(4.dp))
                                    Icon(
                                        imageVector = Icons.Filled.Star,
                                        contentDescription = null,
                                        tint = if (following) tokens.colors.accent else tokens.colors.textMuted,
                                        modifier = Modifier.size(17.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FollowSportChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val tokens = MaterialTheme.nuvio
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        color = if (selected) tokens.colors.overlaySelected else tokens.colors.surfaceCard,
    ) {
        Text(
            text = label,
            modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp),
            style = MaterialTheme.typography.labelSmall,
            color = if (selected) tokens.colors.textPrimary else tokens.colors.textSecondary,
        )
    }
}

private fun countLabel(count: Int, noun: String): String =
    if (count == 1) "1 $noun" else "$count ${noun}s"

private fun latestScoringText(game: SportsGame): String {
    if (game.hasTeams) {
        val home = game.home
        val away = game.away
        if (home != null && away != null && (home.score.isNotBlank() || away.score.isNotBlank())) {
            return "${away.displayName} ${away.score.ifBlank { "-" }} – ${home.score.ifBlank { "-" }} ${home.displayName}"
        }
    }
    return when {
        game.statusDetail.isNotBlank() -> game.statusDetail
        game.live -> "Live now"
        game.finished -> "Game finished"
        else -> "No scoring yet"
    }
}
