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

internal data class SportsUiState(
    val loaded: Boolean = false,
    val loading: Boolean = false,
    val error: String? = null,
    val day: String = "",
    val games: List<SportsGame> = emptyList(),
    val follows: List<SportsFollow> = emptyList(),
    val picks: Map<String, SportsPick> = emptyMap(),
    val selectedLeagueId: String? = null,
    val selectedGameId: String? = null,
    val followFilter: String? = null,
    val mode: SportsViewMode = SportsViewMode.ALL_EVENTS,
    val selectedSport: String? = null,
    val hiddenLeagues: Set<String> = emptySet(),
    val lastUpdatedMs: Long = 0L,
    val matchVersion: Int = 0,
) {
    val selectedGame: SportsGame?
        get() = games.firstOrNull { it.matchKey == selectedGameId || it.id == selectedGameId }

    val visibleGames: List<SportsGame>
        get() {
            var list = games
            if (selectedSport != null) list = list.filter { it.league.sport == selectedSport }
            if (hiddenLeagues.isNotEmpty()) list = list.filter { it.league.id !in hiddenLeagues }
            if (selectedLeagueId != null) list = list.filter { it.league.id == selectedLeagueId }
            if (followFilter != null) {
                list = list.filter { game -> game.teams.any { it.key == followFilter } }
            }
            if (mode == SportsViewMode.MY_SPORTS) {
                val followed = follows.map { it.teamKey }.toSet()
                list = list.filter { game -> game.teams.any { it.key in followed } }
            }
            return list.sortedWith(compareBy({ it.state != "in" }, { it.startMs }))
        }

    val visibleLeagues: List<SportsLeague>
        get() = sportsLeagues.filter { league ->
            league.id !in hiddenLeagues && games.any { it.league.id == league.id }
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
    private var persisted = SportsPersistedState()
    private val cache = mutableMapOf<String, Pair<Long, List<SportsGame>>>()

    /** The follows, channel picks and hidden leagues saved in the account. */
    fun exportForSync(): String? {
        if (!initialized) ensureLoaded()
        val state = _state.value
        return runCatching {
            json.encodeToString(
                SportsPersistedState(
                    follows = state.follows,
                    picks = state.picks.values.toList(),
                    hiddenLeagues = state.hiddenLeagues,
                ),
            )
        }.getOrNull()
    }

    /** Applies the copy pulled from the account. The account is authoritative for these lists. */
    fun applyAccountSetup(payload: String) {
        val restored = runCatching {
            json.decodeFromString<SportsPersistedState>(payload)
        }.getOrNull() ?: return
        val current = _state.value
        if (
            current.follows == restored.follows &&
            current.picks.values.toList() == restored.picks &&
            current.hiddenLeagues == restored.hiddenLeagues
        ) {
            return
        }
        initialized = true
        persisted = restored
        _state.update { state ->
            state.copy(
                follows = restored.follows,
                picks = restored.picks.associateBy { pick -> pick.gameKey },
                hiddenLeagues = restored.hiddenLeagues,
                matchVersion = state.matchVersion + 1,
            )
        }
        persist()
    }

    fun ensureLoaded() {
        if (initialized) return
        initialized = true
        persisted = readPersisted()
        val day = SportsTime.todayIso().ifBlank { "2026-01-01" }
        _state.update {
            it.copy(
                loaded = true,
                follows = persisted.follows,
                picks = persisted.picks.associateBy { pick -> pick.gameKey },
                hiddenLeagues = persisted.hiddenLeagues,
                day = day,
            )
        }
        refresh()
    }

    /** Reloads follows and picks after the active profile changes. */
    fun reloadForProfile() {
        if (!initialized) return
        persisted = readPersisted()
        _state.update { state ->
            state.copy(
                follows = persisted.follows,
                picks = persisted.picks.associateBy { pick -> pick.gameKey },
                hiddenLeagues = persisted.hiddenLeagues,
                selectedGameId = null,
                matchVersion = state.matchVersion + 1,
            )
        }
    }

    fun selectDay(isoDate: String) {
        if (isoDate.isBlank() || isoDate == _state.value.day) return
        _state.update { it.copy(day = isoDate, games = emptyList(), selectedGameId = null) }
        refresh()
    }

    fun selectLeague(leagueId: String?) {
        _state.update { it.copy(selectedLeagueId = leagueId) }
    }

    fun selectMode(mode: SportsViewMode) {
        _state.update { it.copy(mode = mode, followFilter = null, selectedLeagueId = null) }
    }

    fun selectSport(sport: String?) {
        _state.update { it.copy(selectedSport = if (it.selectedSport == sport) null else sport) }
    }

    fun toggleLeagueVisibility(leagueId: String) {
        _state.update { state ->
            state.copy(
                hiddenLeagues = if (leagueId in state.hiddenLeagues) {
                    state.hiddenLeagues - leagueId
                } else {
                    state.hiddenLeagues + leagueId
                },
            )
        }
        persist()
    }

    fun showAllLeagues() {
        _state.update { it.copy(hiddenLeagues = emptySet()) }
        persist()
    }

    fun clearFilters() {
        _state.update {
            it.copy(
                selectedSport = null,
                selectedLeagueId = null,
                followFilter = null,
                mode = SportsViewMode.ALL_EVENTS,
            )
        }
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
        persist()
    }

    fun unfollow(teamKey: String) {
        val current = _state.value.follows
        val next = current.filterNot { it.teamKey == teamKey }
        if (next.size == current.size) return
        _state.update { it.copy(follows = next) }
        persist()
    }

    fun followFor(team: SportsTeam): SportsFollow? =
        _state.value.follows.firstOrNull { it.teamKey == team.key }

    /** Saves the user's own channel choice for one game. */
    fun setManualPick(game: SportsGame, channel: IptvChannel) {
        val pick = SportsPick(
            gameKey = game.matchKey,
            channelKey = channel.key,
            channelName = channel.name,
            playlistName = channel.playlistName,
            savedAtMs = SportsTime.nowMs(),
        )
        _state.update { state ->
            state.copy(
                picks = state.picks + (game.matchKey to pick),
                matchVersion = state.matchVersion + 1,
            )
        }
        persist()
    }

    fun clearManualPick(game: SportsGame) {
        _state.update { state ->
            state.copy(
                picks = state.picks - game.matchKey,
                matchVersion = state.matchVersion + 1,
            )
        }
        persist()
    }

    fun rematch() {
        _state.update { it.copy(matchVersion = it.matchVersion + 1) }
    }

    /**
     * Channels that look like they carry the game. A channel the user picked by
     * hand comes first, whatever the guide says. The rest are ranked by evidence
     * in [SportsMatcher].
     */
    fun channelsFor(game: SportsGame): List<SportsChannelHit> {
        val iptv = IptvRepository.uiState.value
        val ranked = SportsMatcher.rank(
            game = game,
            channels = iptv.channels,
            programmesFor = { channel -> iptv.programmesFor(channel) },
            nowMs = SportsTime.nowMs(),
            hiddenChannels = iptv.hiddenChannels,
            hiddenGroups = iptv.hiddenGroups,
        )
        val manual = _state.value.picks[game.matchKey]?.let { pick ->
            iptv.channels.firstOrNull { channel ->
                channel.key == pick.channelKey &&
                    channel.key !in iptv.hiddenChannels &&
                    channel.groupId !in iptv.hiddenGroups
            }?.let { channel ->
                SportsChannelHit(
                    channel = channel,
                    reason = "Your pick",
                    confidence = SportsMatchConfidence.MANUAL,
                )
            }
        }
        return if (manual == null) {
            ranked
        } else {
            listOf(manual) + ranked.filterNot { hit -> hit.channel.key == manual.channel.key }
        }
    }

    private fun persist() {
        val state = _state.value
        persisted = SportsPersistedState(
            follows = state.follows,
            picks = state.picks.values.toList(),
            hiddenLeagues = state.hiddenLeagues,
        )
        val encoded = runCatching { json.encodeToString(persisted) }.getOrNull() ?: return
        SportsStorage.saveFollows(encoded)
    }

    private fun readPersisted(): SportsPersistedState {
        val payload = SportsStorage.loadFollows() ?: return SportsPersistedState()
        runCatching { json.decodeFromString<SportsPersistedState>(payload) }
            .getOrNull()
            ?.let { return it }
        // Older builds stored a bare list of follows.
        return runCatching {
            SportsPersistedState(follows = json.decodeFromString<List<SportsFollow>>(payload))
        }.getOrDefault(SportsPersistedState())
    }
}
