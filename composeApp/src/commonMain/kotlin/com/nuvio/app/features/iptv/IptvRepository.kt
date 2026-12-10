package com.nuvio.app.features.iptv

import com.nuvio.app.features.player.PlayerLaunch
import com.nuvio.app.features.profiles.ProfileRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

internal data class IptvUiState(
    val loaded: Boolean = false,
    val refreshing: Boolean = false,
    val status: String? = null,
    val error: String? = null,
    val playlists: List<IptvPlaylist> = emptyList(),
    val epgSources: List<IptvEpgSource> = emptyList(),
    val groups: List<IptvGroup> = emptyList(),
    val channels: List<IptvChannel> = emptyList(),
    val programmes: Map<String, List<IptvProgramme>> = emptyMap(),
    val vodCategories: List<IptvVodCategory> = emptyList(),
    val vodItems: List<IptvVodItem> = emptyList(),
    val favorites: Set<String> = emptySet(),
    val recent: List<String> = emptyList(),
    val hiddenGroups: Set<String> = emptySet(),
    val hiddenChannels: Set<String> = emptySet(),
    val streamFormat: IptvStreamFormat = IptvStreamFormat.AUTO,
    val selectedPlaylistId: String? = null,
    val selectedGroupId: String = IptvGroup.ALL,
    val selectedChannelKey: String? = null,
    val vodDetails: IptvVodDetails? = null,
    val loadingVodDetails: Boolean = false,
    val lastUpdatedMs: Long = 0L,
) {
    fun channelsIn(groupId: String, playlistFilter: String?): List<IptvChannel> {
        val scoped = if (playlistFilter.isNullOrBlank()) {
            channels
        } else {
            channels.filter { it.playlistId == playlistFilter }
        }
        val visible = scoped.filterNot { channel -> channel.key in hiddenChannels || channel.groupId in hiddenGroups }
        return when (groupId) {
            IptvGroup.ALL -> visible
            IptvGroup.FAVORITES -> visible.filter { it.key in favorites }
            IptvGroup.RECENT -> {
                val order = recent.withIndex().associate { (index, key) -> key to index }
                visible.filter { it.key in order }.sortedBy { order[it.key] }
            }
            else -> visible.filter { it.groupId == groupId }
        }
    }

    fun programmesFor(channel: IptvChannel): List<IptvProgramme> =
        channel.epgChannelId?.let { programmes[it] }.orEmpty()

    fun nowAndNext(channel: IptvChannel, nowMs: Long): Pair<IptvProgramme?, IptvProgramme?> {
        val list = programmesFor(channel)
        if (list.isEmpty()) return null to null
        var current: IptvProgramme? = null
        var next: IptvProgramme? = null
        for (programme in list) {
            if (programme.isLive(nowMs)) {
                current = programme
            } else if (programme.startMs > nowMs) {
                next = programme
                break
            }
        }
        return current to next
    }
}

/**
 * The IPTV feature state. Built only from the user's own sources: nothing is bundled.
 * A refresh downloads the channels, guide and (for Xtream) the provider's movies and
 * series; the setup is kept in the app data folder between launches.
 */
internal object IptvRepository {
    private const val GUIDE_INTERVAL_MS = 12 * 60 * 60 * 1000L
    private const val RECENT_LIMIT = 24

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val _state = MutableStateFlow(IptvUiState())
    val uiState: StateFlow<IptvUiState> = _state.asStateFlow()

    private var initialized = false
    private var refreshJob: Job? = null
    private var guideJob: Job? = null
    private var refreshQueued = false
    private var guideQueued = false
    private var guideQueuedForce = false
    private var detailsJob: Job? = null
    private var guideUpdatedMs: Map<String, Long> = emptyMap()

    fun ensureLoaded() {
        if (initialized) return
        initialized = true
        val persisted = readPersisted()
        if (persisted == null) {
            _state.update { it.copy(loaded = true) }
            return
        }
        guideUpdatedMs = persisted.guideUpdatedMs
        _state.update { state ->
            state.copy(
                loaded = true,
                playlists = persisted.playlists,
                epgSources = persisted.epgSources,
                favorites = persisted.favorites,
                recent = persisted.recent,
                hiddenGroups = persisted.hiddenGroups,
                hiddenChannels = persisted.hiddenChannels,
                streamFormat = persisted.streamFormat,
                selectedChannelKey = persisted.lastChannelKey,
                selectedPlaylistId = persisted.selectedPlaylistId,
                lastUpdatedMs = persisted.lastUpdatedMs,
            )
        }
        if (refreshJob?.isActive != true && persisted.playlists.any { it.enabled }) {
            // Channels and guide rows are rebuilt from the providers, so they are not stored;
            // refresh whenever the tab loads instead of showing an empty list for six hours.
            refreshAll(silent = true)
        }
    }

    // ----- sources ---------------------------------------------------------------------

    fun addXtream(
        server: String,
        username: String,
        password: String,
        name: String,
        importLive: Boolean,
        importVod: Boolean,
    ) {
        val cleanServer = IptvLinks.cleanServer(server)
        val user = username.trim()
        val pass = password.trim()
        if (cleanServer.isBlank() || user.isBlank() || pass.isBlank()) {
            showError("Enter the panel server, username and password.")
            return
        }
        addXtreamPlaylist(
            server = cleanServer,
            username = user,
            password = pass,
            name = name.trim().ifBlank { serverLabel(cleanServer) },
            importLive = importLive,
            importVod = importVod,
        )
    }

    /** Adds a login from a pasted get.php / player_api.php link. */
    fun addXtreamLink(link: String, importLive: Boolean, importVod: Boolean) {
        val parsed = IptvLinks.parseXtreamLink(link)
        if (parsed == null) {
            showError("Paste an Xtream link that includes ?username=…&password=…")
            return
        }
        val (server, username, password) = parsed
        addXtreamPlaylist(
            server = server,
            username = username,
            password = password,
            name = serverLabel(server),
            importLive = importLive,
            importVod = importVod,
        )
    }

    private fun addXtreamPlaylist(
        server: String,
        username: String,
        password: String,
        name: String,
        importLive: Boolean,
        importVod: Boolean,
    ) {
        scope.launch {
            _state.update { it.copy(status = "Checking the provider…", error = null) }
            val playlist = IptvPlaylist(
                id = newId(),
                name = name,
                kind = IptvSourceKind.XTREAM,
                server = server,
                username = username,
                password = password,
                importLive = importLive,
                importVod = importVod,
            )
            val bundle = runCatching { IptvApi.loadPlaylist(playlist) }
            bundle.onFailure { error ->
                _state.update {
                    it.copy(
                        status = null,
                        error = "Could not add the playlist: ${friendly(error)}",
                    )
                }
            }
            bundle.onSuccess { result ->
                val account = result.account
                val saved = playlist.copy(
                    expiryMs = account?.expiresAtMs ?: 0L,
                    maxConnections = account?.maxConnections ?: 0,
                    activeConnections = account?.activeConnections ?: 0,
                )
                _state.update { state ->
                    state.copy(
                        status = null,
                        error = null,
                        playlists = state.playlists + saved,
                        selectedPlaylistId = saved.id,
                    )
                }
                guideUpdatedMs = guideUpdatedMs + (saved.id to 0L)
                persist()
                refreshAll()
            }
        }
    }

    fun addM3u(name: String, url: String, userAgent: String) {
        val link = IptvLinks.tidy(url)
        if (link.isBlank()) {
            showError("Enter the playlist's M3U link.")
            return
        }
        val playlist = IptvPlaylist(
            id = newId(),
            name = name.trim().ifBlank { serverLabel(link) },
            kind = IptvSourceKind.M3U,
            m3uUrl = link,
            userAgent = userAgent.trim(),
            importLive = true,
            importVod = true,
        )
        _state.update { state ->
            state.copy(
                playlists = state.playlists + playlist,
                selectedPlaylistId = playlist.id,
                error = null,
            )
        }
        persist()
        refreshAll()
    }

    fun addEpg(name: String, url: String) {
        val link = IptvLinks.tidy(url)
        if (link.isBlank()) {
            showError("Enter the guide's XMLTV link.")
            return
        }
        val source = IptvEpgSource(
            id = newId(),
            name = name.trim().ifBlank { "XMLTV guide" },
            url = link,
        )
        _state.update { state ->
            state.copy(epgSources = state.epgSources + source, error = null)
        }
        persist()
        refreshGuides()
    }

    fun removePlaylist(id: String) {
        _state.update { state ->
            val channels = state.channels.filterNot { it.playlistId == id }
            val playlists = state.playlists.filterNot { it.id == id }
            val liveGuideIds = channels.mapNotNull { it.epgChannelId }.toSet()
            state.copy(
                playlists = playlists,
                channels = channels,
                groups = groupsOf(channels, state.hiddenGroups, state.hiddenChannels),
                programmes = state.programmes.filterKeys { it in liveGuideIds },
                vodItems = state.vodItems.filterNot { it.playlistId == id },
                vodCategories = state.vodCategories.filterNot { it.playlistId == id },
                selectedPlaylistId = state.selectedPlaylistId?.takeIf { it != id },
                selectedGroupId = state.selectedGroupId.takeIf { group ->
                    group == IptvGroup.ALL || group == IptvGroup.FAVORITES || group == IptvGroup.RECENT ||
                        channels.any { it.groupId == group }
                } ?: IptvGroup.ALL,
                selectedChannelKey = state.selectedChannelKey?.takeIf { key ->
                    channels.any { it.key == key && it.key !in state.hiddenChannels }
                },
            )
        }
        guideUpdatedMs = guideUpdatedMs - id
        persist()
    }

    fun removeEpg(id: String) {
        _state.update { state ->
            // Programmes are keyed by guide channel, not by guide source; drop them and reload the
            // remaining guides so a removed source cannot leave stale rows on screen.
            state.copy(
                epgSources = state.epgSources.filterNot { it.id == id },
                programmes = emptyMap(),
            )
        }
        guideUpdatedMs = guideUpdatedMs - id
        persist()
        refreshGuides(force = true)
    }

    fun refreshAll(silent: Boolean = false) {
        if (refreshJob?.isActive == true) {
            // A source was added or a setup restored while the startup refresh ran; run once
            // more when it finishes instead of silently dropping the change.
            refreshQueued = true
            return
        }
        val playlists = _state.value.playlists.filter { it.enabled }
        if (playlists.isEmpty()) {
            if (!silent) {
                _state.update { it.copy(status = "Add an Xtream login or an M3U playlist first.") }
            }
            return
        }
        refreshJob = scope.launch {
            _state.update {
                it.copy(
                    refreshing = true,
                    error = null,
                    status = if (silent) null else "Refreshing playlists…",
                )
            }
            val channels = mutableListOf<IptvChannel>()
            val vodCategories = mutableListOf<IptvVodCategory>()
            val vodItems = mutableListOf<IptvVodItem>()
            val updatedPlaylists = mutableListOf<IptvPlaylist>()
            val failures = mutableListOf<String>()
            val failedPlaylistIds = mutableSetOf<String>()
            for (playlist in playlists) {
                _state.update { it.copy(status = "Loading ${playlist.name}…") }
                val result = runCatching { IptvApi.loadPlaylist(playlist) }
                result.onSuccess { bundle ->
                    channels += bundle.channels.map { channel ->
                        channel.copy(groupId = groupKey(channel.groupName))
                    }
                    vodCategories += bundle.vodCategories
                    vodItems += bundle.vodItems
                    updatedPlaylists += playlist.copy(
                        expiryMs = bundle.account?.expiresAtMs ?: playlist.expiryMs,
                        maxConnections = bundle.account?.maxConnections ?: playlist.maxConnections,
                        activeConnections = bundle.account?.activeConnections ?: playlist.activeConnections,
                    )
                }
                result.onFailure { error ->
                    failures += "${playlist.name}: ${friendly(error)}"
                    failedPlaylistIds += playlist.id
                    updatedPlaylists += playlist
                }
            }
            val mergedPlaylists = _state.value.playlists.map { existing ->
                updatedPlaylists.firstOrNull { it.id == existing.id } ?: existing
            }
            val existingState = _state.value
            // A failed provider must not erase the channels and catalog it loaded last time;
            // otherwise one transient error leaves the tab empty until the next success.
            val retainedChannels = existingState.channels.filter { it.playlistId in failedPlaylistIds }
            val retainedCategories = existingState.vodCategories.filter { it.playlistId in failedPlaylistIds }
            val retainedVod = existingState.vodItems.filter { it.playlistId in failedPlaylistIds }
            val dedupedChannels = (channels + retainedChannels).distinctBy { it.key }
            val dedupedVod = (vodItems + retainedVod).distinctBy { it.key }
            val livePlaylistIds = existingState.playlists.map { it.id }.toSet()
            val currentChannels = dedupedChannels.filter { it.playlistId in livePlaylistIds }
            val groups = groupsOf(currentChannels, existingState.hiddenGroups, existingState.hiddenChannels)
            val selectable = currentChannels.filterNot {
                it.key in existingState.hiddenChannels || it.groupId in existingState.hiddenGroups
            }
            val selected = existingState.selectedChannelKey
                ?.takeIf { key -> selectable.any { it.key == key } }
                ?: selectable.firstOrNull()?.key
            _state.update {
                it.copy(
                    refreshing = false,
                    status = null,
                    error = if (failures.isEmpty()) null else failures.joinToString("\n"),
                    playlists = mergedPlaylists,
                    channels = currentChannels,
                    groups = groups,
                    vodCategories = (vodCategories + retainedCategories)
                        .distinctBy { "${it.playlistId}|${it.kind}|${it.id}|${it.name}" },
                    vodItems = dedupedVod,
                    selectedChannelKey = selected,
                    lastUpdatedMs = if (failures.isEmpty()) now() else it.lastUpdatedMs,
                )
            }
            persist()
            refreshGuides()
            refreshJob = null
            if (refreshQueued) {
                refreshQueued = false
                refreshAll(silent = true)
            }
        }
    }

    fun refreshGuides(force: Boolean = false) {
        if (guideJob?.isActive == true) {
            // Queue every request, not only forced ones: a guide added while another guide
            // load is running must still be fetched when that load finishes.
            guideQueued = true
            guideQueuedForce = guideQueuedForce || force
            return
        }
        guideJob = scope.launch {
            try {
                val state = _state.value
                val allowed = state.channels.mapNotNull { it.epgChannelId?.takeIf { id -> id.isNotBlank() } }.toSet()
                if (allowed.isEmpty()) return@launch
                val merged = HashMap<String, List<IptvProgramme>>()
                val failures = mutableListOf<String>()
            for (playlist in state.playlists.filter { it.loadsXtreamGuide() }) {
                val playlistIds = state.channels
                    .filter { it.playlistId == playlist.id }
                    .mapNotNull { it.epgChannelId?.takeIf { id -> id.isNotBlank() } }
                    .toSet()
                if (playlistIds.isEmpty()) continue
                val last = guideUpdatedMs[playlist.id] ?: 0L
                if (!force && now() - last < GUIDE_INTERVAL_MS) continue
                _state.update { it.copy(status = "Loading the guide for ${playlist.name}…") }
                val result = runCatching {
                    IptvApi.loadGuide(playlist.xmltvUrl(), playlistIds)
                }
                result.onSuccess { bundle ->
                    bundle.programmes.forEach { (id, list) -> merged[id] = list }
                    guideUpdatedMs = guideUpdatedMs + (playlist.id to now())
                }
                result.onFailure { error ->
                    failures += "Guide (${playlist.name}): ${friendly(error)}"
                }
            }
            for (source in state.epgSources.filter { it.enabled }) {
                val last = guideUpdatedMs[source.id] ?: 0L
                if (!force && now() - last < GUIDE_INTERVAL_MS) continue
                _state.update { it.copy(status = "Loading ${source.name}…") }
                val result = runCatching { IptvApi.loadGuide(source.url, allowed) }
                result.onSuccess { bundle ->
                    bundle.programmes.forEach { (id, list) -> merged[id] = list }
                    guideUpdatedMs = guideUpdatedMs + (source.id to now())
                }
                result.onFailure { error ->
                    failures += "${source.name}: ${friendly(error)}"
                }
            }
            _state.update {
                it.copy(
                    status = null,
                    programmes = if (merged.isEmpty()) it.programmes else it.programmes + merged,
                    error = if (failures.isEmpty()) it.error else {
                        listOfNotNull(it.error, failures.joinToString("\n")).joinToString("\n")
                    },
                )
            }
                persist()
            } finally {
                guideJob = null
                if (guideQueued) {
                    val nextForce = guideQueuedForce
                    guideQueued = false
                    guideQueuedForce = false
                    refreshGuides(force = nextForce)
                }
            }
        }
    }

    // ----- selection -------------------------------------------------------------------

    fun selectGroup(groupId: String) {
        _state.update { it.copy(selectedGroupId = groupId) }
    }

    fun selectPlaylistFilter(playlistId: String?) {
        // A group from another source may not exist in the newly picked one; the group list
        // only offers groups with channels, so restart from All channels.
        _state.update { it.copy(selectedPlaylistId = playlistId, selectedGroupId = IptvGroup.ALL) }
    }

    fun selectChannel(channel: IptvChannel) {
        _state.update { it.copy(selectedChannelKey = channel.key) }
    }

    fun toggleFavorite(channel: IptvChannel) {
        _state.update { state ->
            val favorites = if (channel.key in state.favorites) {
                state.favorites - channel.key
            } else {
                state.favorites + channel.key
            }
            state.copy(favorites = favorites)
        }
        persist()
    }

    fun hideGroup(groupId: String) {
        _state.update { state ->
            val hidden = state.hiddenGroups + groupId
            val selectable = state.channels.filterNot {
                it.groupId == groupId || it.groupId in hidden || it.key in state.hiddenChannels
            }
            state.copy(
                hiddenGroups = hidden,
                groups = state.groups.filterNot { it.id == groupId },
                selectedGroupId = if (state.selectedGroupId == groupId) IptvGroup.ALL else state.selectedGroupId,
                selectedChannelKey = state.selectedChannelKey
                    ?.takeIf { key -> selectable.any { it.key == key } }
                    ?: selectable.firstOrNull()?.key,
            )
        }
        persist()
    }

    fun unhideGroup(groupId: String) {
        _state.update { state ->
            val hidden = state.hiddenGroups - groupId
            state.copy(
                hiddenGroups = hidden,
                groups = groupsOf(state.channels, hidden, state.hiddenChannels),
            )
        }
        persist()
    }

    fun hideChannel(channel: IptvChannel) {
        _state.update { state ->
            val selectable = state.channels.filterNot {
                it.key == channel.key || it.key in state.hiddenChannels || it.groupId in state.hiddenGroups
            }
            state.copy(
                hiddenChannels = state.hiddenChannels + channel.key,
                selectedChannelKey = state.selectedChannelKey
                    ?.takeIf { it != channel.key }
                    ?: selectable.firstOrNull()?.key,
            )
        }
        persist()
    }

    fun unhideChannel(key: String) {
        _state.update { it.copy(hiddenChannels = it.hiddenChannels - key) }
        persist()
    }

    fun setStreamFormat(format: IptvStreamFormat) {
        _state.update { it.copy(streamFormat = format) }
        persist()
    }

    /** Restores a setup copied from another install (or from this one before a reset). */
    fun importSetup(payload: String) {
        val restored = runCatching { json.decodeFromString<IptvPersistedState>(payload) }.getOrNull()
        if (restored == null) {
            showError("That text is not a Rooster TV setup.")
            return
        }
        guideUpdatedMs = restored.guideUpdatedMs
        _state.update { state ->
            state.copy(
                playlists = restored.playlists,
                epgSources = restored.epgSources,
                favorites = restored.favorites,
                recent = restored.recent,
                hiddenGroups = restored.hiddenGroups,
                hiddenChannels = restored.hiddenChannels,
                streamFormat = restored.streamFormat,
                selectedPlaylistId = restored.selectedPlaylistId,
                selectedChannelKey = restored.lastChannelKey,
                error = null,
            )
        }
        persist()
        refreshAll()
    }

    // ----- details ---------------------------------------------------------------------

    fun openVodDetails(item: IptvVodItem) {
        detailsJob?.cancel()
        // Show the overlay straight away with what the provider list already knew, then fill
        // in the plot, cast and episodes when the details call answers.
        _state.update { it.copy(loadingVodDetails = true, vodDetails = IptvVodDetails(item = item)) }
        detailsJob = scope.launch {
            val playlist = _state.value.playlists.firstOrNull { it.id == item.playlistId }
            if (playlist == null) {
                _state.update { it.copy(loadingVodDetails = false) }
                return@launch
            }
            val result = runCatching {
                if (item.kind == IptvVodKind.SERIES) {
                    IptvApi.seriesInfo(playlist, item.id)
                } else {
                    IptvApi.movieInfo(playlist, item.id)
                }
            }
            result.onSuccess { info ->
                _state.update {
                    it.copy(
                        loadingVodDetails = false,
                        vodDetails = IptvVodDetails(
                            item = item,
                            plot = info.plot,
                            cast = info.cast,
                            director = info.director,
                            genres = info.genres,
                            releaseDate = info.releaseDate,
                            duration = info.duration,
                            seasons = info.seasons,
                        ),
                    )
                }
            }
            result.onFailure { error ->
                _state.update {
                    it.copy(
                        loadingVodDetails = false,
                        vodDetails = IptvVodDetails(item = item),
                        error = "Could not load the details: ${friendly(error)}",
                    )
                }
            }
        }
    }

    fun closeVodDetails() {
        detailsJob?.cancel()
        _state.update { it.copy(vodDetails = null, loadingVodDetails = false) }
    }

    fun clearError() {
        _state.update { it.copy(error = null) }
    }

    // ----- playback --------------------------------------------------------------------

    fun channelLaunch(channel: IptvChannel): PlayerLaunch? {
        val playlist = _state.value.playlists.firstOrNull { it.id == channel.playlistId } ?: return null
        val extension = when (_state.value.streamFormat) {
            IptvStreamFormat.HLS -> "m3u8"
            else -> "ts"
        }
        val url = channel.directUrl
            ?: if (playlist.isXtream) playlist.liveStreamUrl(channel.streamId, extension) else return null
        return playerLaunch(
            title = channel.name,
            url = url,
            logo = channel.logo,
            subtitle = channel.groupName,
            provider = playlist.name,
            parentKey = "iptv:channel:${channel.key}",
            parentType = "channel",
            videoId = null,
            contentType = "channel",
            headers = headersFor(playlist),
        )
    }

    fun vodLaunch(item: IptvVodItem, episode: IptvEpisode? = null): PlayerLaunch? {
        val playlist = _state.value.playlists.firstOrNull { it.id == item.playlistId } ?: return null
        val url = (
            item.directUrl
                ?: if (episode != null) {
                    if (playlist.isXtream) {
                        playlist.seriesStreamUrl(episode.id, episode.containerExtension)
                    } else {
                        null
                    }
                } else if (playlist.isXtream) {
                    playlist.movieStreamUrl(item.id, item.containerExtension)
                } else {
                    null
                }
            ) ?: return null
        val title = episode?.let { "${item.name} • S${it.season} E${it.episode}" } ?: item.name
        return playerLaunch(
            title = title,
            url = url,
            logo = item.logo,
            subtitle = episode?.title ?: item.name,
            provider = playlist.name,
            parentKey = "iptv:${item.key}",
            parentType = if (item.kind == IptvVodKind.MOVIE) "movie" else "series",
            videoId = "iptv:${item.key}${episode?.let { ":${it.season}:${it.episode}" } ?: ""}",
            contentType = "iptv",
            headers = headersFor(playlist),
        )
    }

    private fun playerLaunch(
        title: String,
        url: String,
        logo: String?,
        subtitle: String?,
        provider: String,
        parentKey: String,
        parentType: String,
        videoId: String?,
        contentType: String,
        headers: Map<String, String> = emptyMap(),
    ): PlayerLaunch = PlayerLaunch(
        profileId = ProfileRepository.activeProfileId,
        title = title,
        sourceUrl = url,
        sourceHeaders = headers,
        sourceResponseHeaders = emptyMap(),
        externalSubtitles = emptyList(),
        streamType = null,
        logo = logo,
        poster = null,
        background = null,
        streamTitle = title,
        streamSubtitle = subtitle,
        providerName = provider,
        providerAddonId = "iptv",
        contentType = contentType,
        videoId = videoId,
        parentMetaId = parentKey,
        parentMetaType = parentType,
    )

    /** Called when the user actually starts a channel, not while the list is drawn. */
    fun markRecent(channel: IptvChannel) {
        _state.update { state ->
            val recent = (listOf(channel.key) + state.recent.filterNot { it == channel.key })
                .take(RECENT_LIMIT)
            state.copy(recent = recent, selectedChannelKey = channel.key)
        }
        persist()
    }

    private fun headersFor(playlist: IptvPlaylist): Map<String, String> =
        if (playlist.kind == IptvSourceKind.M3U && playlist.userAgent.isNotBlank()) {
            mapOf("User-Agent" to playlist.userAgent)
        } else {
            emptyMap()
        }

    // ----- persistence -----------------------------------------------------------------

    private fun readPersisted(): IptvPersistedState? {
        val payload = IptvStorage.read() ?: return null
        return runCatching { json.decodeFromString<IptvPersistedState>(payload) }.getOrNull()
    }

    private fun persist() {
        val state = _state.value
        val persisted = IptvPersistedState(
            playlists = state.playlists,
            epgSources = state.epgSources,
            favorites = state.favorites,
            recent = state.recent,
            hiddenGroups = state.hiddenGroups,
            hiddenChannels = state.hiddenChannels,
            streamFormat = state.streamFormat,
            selectedPlaylistId = state.selectedPlaylistId,
            lastChannelKey = state.selectedChannelKey,
            lastUpdatedMs = state.lastUpdatedMs,
            guideUpdatedMs = guideUpdatedMs,
        )
        val encoded = runCatching { json.encodeToString(persisted) }.getOrNull() ?: return
        IptvStorage.write(encoded)
    }

    // ----- helpers ---------------------------------------------------------------------

    private fun groupsOf(
        channels: List<IptvChannel>,
        hiddenGroups: Set<String>,
        hiddenChannels: Set<String>,
    ): List<IptvGroup> =
        channels
            .filterNot { it.key in hiddenChannels }
            .groupBy { it.groupId }
            .filterKeys { it !in hiddenGroups }
            .map { (id, list) -> IptvGroup(id = id, name = list.first().groupName, channelCount = list.size) }
            .sortedBy { it.name.lowercase() }

    private fun groupKey(name: String): String = "g:" + name.trim().lowercase()

    private fun newId(): String =
        "iptv-${now()}-${(0..0xFFFF).random().toString(16)}"

    private fun serverLabel(server: String): String =
        server.substringAfter("://", server).substringBefore('/').ifBlank { "IPTV" }

    private fun showError(message: String) {
        _state.update { it.copy(error = message) }
    }

    private fun friendly(error: Throwable): String {
        val raw = when (error) {
            is IptvHttpException -> error.message ?: "The provider answered with an error."
            else -> error.message?.takeIf { it.isNotBlank() } ?: error::class.simpleName ?: "Unknown error"
        }
        // Provider links can carry ?username=…&password=…; never render those in the UI.
        return raw
            .replace(Regex("(?i)(username|password|token)=[^&\\s]+"), "$1=…")
            .replace(Regex("https?://\\S+"), "the provider link")
    }

    private fun IptvPlaylist.loadsXtreamGuide(): Boolean = isXtream && importLive

    private fun now(): Long = kotlin.time.Clock.System.now().toEpochMilliseconds()
}
