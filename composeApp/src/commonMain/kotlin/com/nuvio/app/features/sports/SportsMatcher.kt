package com.nuvio.app.features.sports

import com.nuvio.app.features.iptv.IptvChannel
import com.nuvio.app.features.iptv.IptvProgramme

/** How sure the app is that a channel carries a game. */
internal enum class SportsMatchConfidence {
    MANUAL,
    STRONG,
    LIKELY,
    TENTATIVE,
    ;

    val weight: Int
        get() = when (this) {
            MANUAL -> 4
            STRONG -> 3
            LIKELY -> 2
            TENTATIVE -> 1
        }
}

/** One channel from the user's own playlists that looks like it carries a game. */
internal data class SportsChannelHit(
    val channel: IptvChannel,
    val reason: String,
    val confidence: SportsMatchConfidence,
    val programmeTitle: String? = null,
    val programmeStartMs: Long = 0L,
) {
    val strong: Boolean
        get() = confidence == SportsMatchConfidence.MANUAL || confidence == SportsMatchConfidence.STRONG
}

/**
 * Matches a game to channels in the user's own guide. It searches the guide from
 * 8 hours before now to 56 hours after now, the same window the Android app uses.
 *
 * Evidence order:
 * - both teams in a guide title: strong
 * - a team and its league in a guide title: strong
 * - one team in a guide title or description: likely
 * - a team in the channel name only: maybe
 * - a broadcaster in the channel name only: maybe
 *
 * Studio, replay, highlights and press-conference titles are rejected. Anything
 * the user picked by hand is added by SportsRepository, not by this matcher.
 */
internal object SportsMatcher {
    const val WINDOW_BACK_MS = 8L * 3_600_000L
    const val WINDOW_AHEAD_MS = 56L * 3_600_000L

    private const val MAX_HITS = 30

    private val fillerPhrases = listOf(
        "sportscenter",
        "sports center",
        "nba countdown",
        "nfl live",
        "studio",
        "pregame",
        "pre-game",
        "postgame",
        "post-game",
        "halftime",
        "half-time",
        "highlights",
        "classic",
        "replay",
        "encore",
        "best of",
        "breakdown",
        "film room",
        "press conference",
        "red carpet",
        "draw show",
        "talk show",
        "analysis",
        "wrap-up",
        "wrap up",
    )

    private val eventStopWords = setOf(
        "2024", "2025", "2026", "2027",
        "grand", "prix", "race", "round", "session", "day", "final", "finals",
        "cup", "game", "match", "tournament", "championship", "series", "week",
        "night", "the", "and", "vs", "at", "of", "live",
    )

    fun isFillerTitle(title: String): Boolean =
        fillerPhrases.any { phrase -> title.contains(phrase, ignoreCase = true) }

    fun rank(
        game: SportsGame,
        channels: List<IptvChannel>,
        programmesFor: (IptvChannel) -> List<IptvProgramme>,
        nowMs: Long,
        hiddenChannels: Set<String>,
        hiddenGroups: Set<String>,
    ): List<SportsChannelHit> {
        val leagueTokens = listOf(game.league.short, game.league.name)
            .map { it.trim() }
            .filter { it.length >= 3 }
            .distinctBy { it.lowercase() }
        val broadcasts = broadcastTokens(game, leagueTokens)
        val eventTokens = if (game.hasTeams) emptyList() else eventNameTokens(game)
        if (!game.hasTeams && eventTokens.isEmpty()) return emptyList()

        return channels.asSequence()
            .filterNot { channel -> channel.key in hiddenChannels || channel.groupId in hiddenGroups }
            .mapNotNull { channel ->
                bestHit(
                    game = game,
                    channel = channel,
                    listings = programmesFor(channel),
                    nowMs = nowMs,
                    leagueTokens = leagueTokens,
                    broadcasts = broadcasts,
                    eventTokens = eventTokens,
                )
            }
            .sortedWith(
                compareByDescending<SportsChannelHit> { it.confidence.weight }
                    .thenBy { it.channel.groupName.lowercase() }
                    .thenBy { it.channel.name.lowercase() },
            )
            .take(MAX_HITS)
            .toList()
    }

    private fun bestHit(
        game: SportsGame,
        channel: IptvChannel,
        listings: List<IptvProgramme>,
        nowMs: Long,
        leagueTokens: List<String>,
        broadcasts: List<String>,
        eventTokens: List<String>,
    ): SportsChannelHit? {
        var best: Hit? = null
        listings.forEach { programme ->
            if (programme.stopMs < nowMs - WINDOW_BACK_MS) return@forEach
            if (programme.startMs > nowMs + WINDOW_AHEAD_MS) return@forEach
            if (isFillerTitle(programme.title)) return@forEach
            val hit = guideHit(game, programme, leagueTokens, eventTokens) ?: return@forEach
            if (best == null || hit.confidence.weight > best!!.confidence.weight) {
                best = hit.copy(programmeTitle = programme.title, programmeStartMs = programme.startMs)
            }
        }
        best?.let { hit ->
            return SportsChannelHit(
                channel = channel,
                reason = hit.reason,
                confidence = hit.confidence,
                programmeTitle = hit.programmeTitle,
                programmeStartMs = hit.programmeStartMs,
            )
        }

        val nameTeam = game.teams.firstOrNull { team -> teamMatches(channel.name, team) }
        if (nameTeam != null) {
            return SportsChannelHit(
                channel = channel,
                reason = "Channel name matches ${nameTeam.displayName}",
                confidence = SportsMatchConfidence.TENTATIVE,
            )
        }
        if (eventTokens.any { token -> containsWord(channel.name, token) }) {
            return SportsChannelHit(
                channel = channel,
                reason = "Channel name matches the event",
                confidence = SportsMatchConfidence.TENTATIVE,
            )
        }
        val broadcaster = broadcasts.firstOrNull { token ->
            containsWord(channel.name, token) || containsWord(channel.groupName, token)
        }
        if (broadcaster != null) {
            return SportsChannelHit(
                channel = channel,
                reason = "Broadcaster channel ($broadcaster)",
                confidence = SportsMatchConfidence.TENTATIVE,
            )
        }
        return null
    }

    private fun guideHit(
        game: SportsGame,
        programme: IptvProgramme,
        leagueTokens: List<String>,
        eventTokens: List<String>,
    ): Hit? {
        val title = programme.title
        val bothTeams = game.hasTeams && game.teams.all { team -> teamMatches(title, team) }
        if (bothTeams) return Hit("Guide lists both teams", SportsMatchConfidence.STRONG)

        if (!game.hasTeams) {
            val eventHits = eventTokens.count { token -> containsWord(title, token) }
            val leagueHit = leagueTokens.any { token -> containsWord(title, token) }
            return when {
                eventHits >= 2 || (eventHits == 1 && leagueHit) ->
                    Hit("Guide lists the event", SportsMatchConfidence.STRONG)
                eventHits == 1 -> Hit("Guide mentions the event", SportsMatchConfidence.LIKELY)
                else -> null
            }
        }

        val titleTeam = game.teams.firstOrNull { team -> teamMatches(title, team) }
        if (titleTeam != null) {
            val leagueHit = leagueTokens.any { token -> containsWord(title, token) }
            return if (leagueHit) {
                Hit(
                    "Guide lists ${titleTeam.displayName} and ${game.league.short}",
                    SportsMatchConfidence.STRONG,
                )
            } else {
                Hit("Guide lists ${titleTeam.displayName}", SportsMatchConfidence.LIKELY)
            }
        }

        val description = programme.description.orEmpty()
        val descriptionTeam = game.teams.firstOrNull { team -> teamMatches(description, team) }
        if (descriptionTeam != null) {
            return Hit("Description lists ${descriptionTeam.displayName}", SportsMatchConfidence.LIKELY)
        }
        return null
    }

    private fun broadcastTokens(game: SportsGame, leagueTokens: List<String>): List<String> =
        game.broadcasts.split(',', '/', '&', '|')
            .flatMap { part -> listOf(part.trim(), part.trim().substringBefore(" TV").trim()) }
            .filter { token ->
                // A channel that is only the league's own name is not evidence for a game.
                token.length >= 3 && leagueTokens.none { league -> token.contains(league, ignoreCase = true) }
            }
            .distinctBy { it.lowercase() }

    private fun eventNameTokens(game: SportsGame): List<String> =
        game.name.split(Regex("[^A-Za-z0-9]+"))
            .map { it.trim() }
            .filter { it.length >= 4 && it.lowercase() !in eventStopWords }
            .distinctBy { it.lowercase() }

    private fun teamMatches(text: String, team: SportsTeam): Boolean =
        listOf(team.name, team.short, team.abbr)
            .map { it.trim() }
            .filter { it.length >= 3 }
            .any { token -> containsWord(text, token) }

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

    private data class Hit(
        val reason: String,
        val confidence: SportsMatchConfidence,
        val programmeTitle: String? = null,
        val programmeStartMs: Long = 0L,
    )
}
