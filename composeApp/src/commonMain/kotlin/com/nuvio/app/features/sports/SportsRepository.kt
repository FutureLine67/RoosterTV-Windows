package com.nuvio.app.features.sports

import com.nuvio.app.features.iptv.IptvChannel
import com.nuvio.app.features.iptv.IptvRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** A channel from the user's own playlists that looks like it is showing a game. */
internal data class SportsChannelHit(
    val channel: IptvChannel,
    val reason: String,
    val strong: Boolean,
)

internal data class SportsUiState(
    val loaded: Boolean = false,
    val loading: Boolean = false,
    val error: String? = null,
    val day: String = "",
    val games: List<SportsGame> = emptyList(),
    val follows: List<SportsFollow> = emptyList(),
    val selectedLeagueId: String? = null,
    val selectedGameId: String? = null,
    val followFilter: String? = null,
    val lastUpdatedMs: Long = 0L,
) {
    val selectedGame: SportsGame? get() = games.firstOrNull { it.id == selectedGameId }

    val visibleGames: List<SportsGame>
        get() {
            var list = games
            if (selectedLeagueId != null) list = list.filter { it.league.id == selectedLeagueId }
            if (followFilter != null) {
                list = list.filter { game -> game.teams.any { it.key == followFilter } }
            }
            return list.sortedWith(compareBy({ it.state != "in" }, { it.startMs }))
        }

    fun followedLeagues(): List<SportsLeague> {
        val ids = follows.map { it.leagueId }.toSet()
        return sportsLeagues.filter { it.id in ids }
    }
}

/**
 * The Sports tab state. Games come from the same public scoreboard feed as the
 * Rooster TV edge; channels come from the user's own IPTV playlists, matched by
 * the team names in their TV guide.
 */
internal object SportsRepository {
    private const val CACHE_MS = 5 * 60 * 1000L
    private const val MAX_PARALLEL = 6

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val _state = MutableStateFlow(SportsUiState())
    val uiState: StateFlow<SportsUiState> = _state.asStateFlow()

    private var initialized = false
    private var loadJob: Job? = null
    private val cache = mutableMapOf<String, Pair<Long, List<SportsGame>>>()

    fun ensureLoaded() {
        if (initialized) return
        initialized = true
        val follows = readFollows()
        val day = SportsTime.todayIso().ifBlank { "2026-01-01" }
        _state.update { it.copy(loaded = true, follows = follows, day = day) }
        refresh()
    }

    fun selectDay(isoDate: String) {
        if (isoDate.isBlank() || isoDate == _state.value.day) return
        _state.update { it.copy(day = isoDate, games = emptyList(), selectedGameId = null) }
        refresh()
    }

    fun selectLeague(leagueId: String?) {
        _state.update { it.copy(selectedLeagueId = leagueId) }
    }

    fun selectGame(gameId: String?) {
        _state.update { it.copy(selectedGameId = gameId) }
    }

    fun filterByFollow(teamKey: String?) {
        _state.update { it.copy(followFilter = if (it.followFilter == teamKey) null else teamKey) }
    }

    fun refresh() {
        val day = _state.value.day
        if (day.isBlank()) return
        loadJob?.cancel()
        val now = SportsTime.nowMs()
        val cached = cache.filterKeys { it.endsWith("|$day") }
            .filterValues { (time, _) -> now - time < CACHE_MS }
            .values
            .flatMap { it.second }
            .distinctBy { "${it.league.id}|${it.id}" }
        if (cached.isNotEmpty() && _state.value.games.isEmpty()) {
            _state.update { it.copy(games = cached.sortedBy { game -> game.startMs }) }
        }
        _state.update { it.copy(loading = true, error = null) }
        loadJob = scope.launch {
            val loaded = mutableListOf<SportsGame>()
            val failures = mutableListOf<String>()
            sportsLeagues.chunked(MAX_PARALLEL).forEach { chunk ->
                val results = coroutineScope {
                    chunk.map { league ->
                        async {
                            val key = "${league.id}|$day"
                            val hit = cache[key]
                            if (hit != null && now - hit.first < CACHE_MS) {
                                hit.second
                            } else {
                                runCatching { SportsApi.loadScoreboard(league, day) }
                                    .onSuccess { games -> cache[key] = now to games }
                                    .onFailure { failures += league.name }
                                    .getOrDefault(emptyList())
                            }
                        }
                    }.awaitAll()
                }
                loaded += results.flatten()
                _state.update { state ->
                    state.copy(games = loaded.sortedWith(compareBy({ it.state != "in" }, { it.startMs })))
                }
            }
            val error = if (loaded.isEmpty() && failures.isNotEmpty()) {
                "Could not load games from the scoreboard. Check your internet connection."
            } else {
                null
            }
            _state.update { state ->
                state.copy(
                    loading = false,
                    error = error,
                    games = loaded.distinctBy { "${it.league.id}|${it.id}" }
                        .sortedWith(compareBy({ it.state != "in" }, { it.startMs })),
                    lastUpdatedMs = SportsTime.nowMs(),
                    selectedGameId = state.selectedGameId?.takeIf { id -> loaded.any { it.id == id } }
                        ?: loaded.firstOrNull()?.id,
                )
            }
        }
    }

    fun isFollowing(team: SportsTeam): Boolean =
        _state.value.follows.any { it.teamKey == team.key }

    fun toggleFollow(game: SportsGame, team: SportsTeam) {
        val current = _state.value.follows
        val next = if (current.any { it.teamKey == team.key }) {
            current.filterNot { it.teamKey == team.key }
        } else {
            current + SportsFollow(
                teamKey = team.key,
                leagueId = game.league.id,
                name = team.name,
                abbr = team.abbr,
                logo = team.logo,
                color = team.color,
            )
        }
        _state.update { it.copy(follows = next) }
        val encoded = runCatching { json.encodeToString(next) }.getOrNull() ?: return
        SportsStorage.saveFollows(encoded)
    }

    fun followFor(team: SportsTeam): SportsFollow? =
        _state.value.follows.firstOrNull { it.teamKey == team.key }

    /**
     * Channels whose guide, around now, names one of the teams. A guide listing
     * that names both teams is the strongest match, then one team, then a channel
     * whose own name carries the team name.
     */
    fun channelsFor(game: SportsGame): List<SportsChannelHit> {
        val tokens = teamTokens(game)
        if (tokens.isEmpty()) return emptyList()
        val iptv = IptvRepository.uiState.value
        val now = SportsTime.nowMs()
        val hidden = iptv.hiddenChannels
        val hiddenGroups = iptv.hiddenGroups
        val hits = mutableListOf<SportsChannelHit>()
        iptv.channels.forEach { channel ->
            if (channel.key in hidden || channel.groupId in hiddenGroups) return@forEach
            val programmes = iptv.programmesFor(channel)
                .filter { it.stopMs >= now - 2 * 3_600_000L && it.startMs <= now + 6 * 3_600_000L }
            val hitsInGuide = programmes.count { programme -> tokens.any { token -> containsWord(programme.title, token) } }
            val reason: String
            val strong: Boolean
            when {
                hitsInGuide >= 2 -> {
                    reason = "Guide lists both teams"
                    strong = true
                }
                hitsInGuide == 1 -> {
                    reason = "Guide lists a team"
                    strong = true
                }
                tokens.any { token -> containsWord(channel.name, token) } -> {
                    reason = "Channel name matches"
                    strong = false
                }
                else -> return@forEach
            }
            hits += SportsChannelHit(channel = channel, reason = reason, strong = strong)
        }
        return hits.sortedWith(compareBy({ !it.strong }, { it.channel.groupName }, { it.channel.name })).take(20)
    }

    private fun teamTokens(game: SportsGame): List<String> = buildList {
        game.teams.forEach { team ->
            listOf(team.name, team.short, team.abbr)
                .map { it.trim() }
                .filter { it.length >= 3 }
                .forEach { add(it) }
        }
    }.distinctBy { it.lowercase() }

    private fun containsWord(text: String, token: String): Boolean {
        if (text.isBlank() || token.isBlank()) return false
        val lower = text.lowercase()
        val needle = token.lowercase()
        var start = lower.indexOf(needle)
        while (start >= 0) {
            val before = lower.getOrNull(start - 1)
            val after = lower.getOrNull(start + needle.length)
            val beforeOk = before == null || !before.isLetterOrDigit()
            val afterOk = after == null || !after.isLetterOrDigit()
            if (beforeOk && afterOk) return true
            start = lower.indexOf(needle, start + 1)
        }
        return false
    }

    private fun readFollows(): List<SportsFollow> {
        val payload = SportsStorage.loadFollows() ?: return emptyList()
        return runCatching { json.decodeFromString<List<SportsFollow>>(payload) }.getOrDefault(emptyList())
    }
}
