package com.nuvio.app.features.sports

import kotlinx.serialization.Serializable

/**
 * One league in the Rooster TV sports set. The list matches the leagues the
 * Rooster TV edge feed serves, so the desktop app shows the same competitions.
 */
internal enum class SportsViewMode {
    MY_SPORTS,
    ALL_EVENTS,
    TABLES,
    LEAGUE_NETWORKS,
}

internal data class SportsLeague(
    val id: String,
    val sport: String,
    val name: String,
    val short: String,
    val homeFirst: Boolean = false,
    /** Racing, fights, golf and tennis list entrants rather than two teams. */
    val teamSport: Boolean = true,
)

internal val sportsLeagues: List<SportsLeague> = listOf(
    SportsLeague("football/nfl", "American football", "NFL", "NFL"),
    SportsLeague("football/college-football", "American football", "College Football", "NCAAF"),
    SportsLeague("football/cfl", "American football", "CFL", "CFL"),
    SportsLeague("basketball/nba", "Basketball", "NBA", "NBA"),
    SportsLeague("basketball/wnba", "Basketball", "WNBA", "WNBA"),
    SportsLeague("basketball/mens-college-basketball", "Basketball", "Men's College Basketball", "NCAAM"),
    SportsLeague("basketball/womens-college-basketball", "Basketball", "Women's College Basketball", "NCAAW"),
    SportsLeague("basketball/nba-development", "Basketball", "G League", "G LEAGUE"),
    SportsLeague("baseball/mlb", "Baseball", "MLB", "MLB"),
    SportsLeague("hockey/nhl", "Hockey", "NHL", "NHL"),
    SportsLeague("soccer/eng.1", "Football", "Premier League", "EPL", homeFirst = true),
    SportsLeague("soccer/esp.1", "Football", "LaLiga", "LALIGA", homeFirst = true),
    SportsLeague("soccer/ita.1", "Football", "Serie A", "SERIE A", homeFirst = true),
    SportsLeague("soccer/ger.1", "Football", "Bundesliga", "BUNDES", homeFirst = true),
    SportsLeague("soccer/fra.1", "Football", "Ligue 1", "LIGUE 1", homeFirst = true),
    SportsLeague("soccer/uefa.champions", "Football", "Champions League", "UCL", homeFirst = true),
    SportsLeague("soccer/usa.1", "Football", "MLS", "MLS", homeFirst = true),
    SportsLeague("soccer/usa.nwsl", "Football", "NWSL", "NWSL", homeFirst = true),
    SportsLeague("soccer/mex.1", "Football", "Liga MX", "LIGA MX", homeFirst = true),
    SportsLeague("soccer/eng.2", "Football", "Championship", "EFL", homeFirst = true),
    SportsLeague("soccer/sco.1", "Football", "Scottish Premiership", "SPFL", homeFirst = true),
    SportsLeague("cricket/8048", "Cricket", "Indian Premier League", "IPL"),
    SportsLeague("rugby/180659", "Rugby", "Six Nations", "6N", homeFirst = true),
    SportsLeague("rugby-league/3", "Rugby", "NRL", "NRL"),
    SportsLeague("racing/f1", "Racing", "Formula 1", "F1", teamSport = false),
    SportsLeague("mma/ufc", "Fighting", "UFC", "UFC", teamSport = false),
    SportsLeague("tennis/atp", "Tennis", "ATP", "ATP", teamSport = false),
    SportsLeague("tennis/wta", "Tennis", "WTA", "WTA", teamSport = false),
    SportsLeague("golf/pga", "Golf", "PGA Tour", "PGA", teamSport = false),
)

internal data class SportsTeam(
    val id: String,
    val name: String,
    val short: String,
    val abbr: String,
    val logo: String,
    val color: Long?,
    val score: String,
    val record: String,
    val winner: Boolean,
    val home: Boolean,
) {
    /** Stable key for follows, across days and score updates. */
    val key: String get() = "${abbr.ifBlank { name }}|$name".lowercase()

    val displayName: String get() = short.ifBlank { name }
}

internal data class SportsGame(
    val id: String,
    val league: SportsLeague,
    val name: String,
    val shortName: String,
    val startMs: Long,
    val state: String,
    val statusDetail: String,
    val statusShort: String,
    val home: SportsTeam?,
    val away: SportsTeam?,
    val broadcasts: String,
) {
    val live: Boolean get() = state == "in"
    val finished: Boolean get() = state == "post"

    val teams: List<SportsTeam> get() = listOfNotNull(home, away)

    val hasTeams: Boolean get() = home != null && away != null

    /** Stable key for a manual channel pick, across score updates. */
    val matchKey: String get() = "${league.id}|$id"

    /** The two team names and the league, used to find the game in a TV guide. */
    val matchText: String
        get() = buildString {
            append(league.name)
            append(' ')
            append(shortName)
            append(' ')
            append(name)
            teams.forEach { team ->
                append(' ')
                append(team.name)
                append(' ')
                append(team.short)
                append(' ')
                append(team.abbr)
            }
        }
}

/** A followed team, kept on this computer. */
@Serializable
internal data class SportsFollow(
    val teamKey: String,
    val leagueId: String,
    val name: String,
    val abbr: String,
    val logo: String = "",
    val color: Long? = null,
)

/** A channel the user picked by hand for one game. */
@Serializable
internal data class SportsPick(
    val gameKey: String,
    val channelKey: String,
    val channelName: String,
    val playlistName: String,
    val savedAtMs: Long = 0L,
)

/** Everything the Sports tab keeps on this computer. */
@Serializable
internal data class SportsPersistedState(
    val follows: List<SportsFollow> = emptyList(),
    val picks: List<SportsPick> = emptyList(),
    /** Leagues the user removed from the league list. */
    val hiddenLeagues: Set<String> = emptySet(),
)

/** Platform storage for the sports follows. Installed by the desktop entry point. */
internal object SportsStorage {
    var loadFollows: () -> String? = { null }
    var saveFollows: (String) -> Unit = {}
}

/** Clock helpers. The desktop entry point installs them with the computer's time zone. */
internal object SportsTime {
    var nowMs: () -> Long = { 0L }
    var todayIso: () -> String = { "" }
    var shiftIso: (String, Int) -> String = { date, _ -> date }
    var isoOf: (Long) -> String = { "" }
    var dayLabel: (String) -> String = { date -> date }
    var clock: (Long) -> String = { epochMs -> ((epochMs.coerceAtLeast(0L) / 60_000L) % 1_440L).toString() }
}

/** The ISO date (yyyy-MM-dd) a scoreboard date is requested with (yyyyMMdd). */
internal fun SportsLeague.dateParam(isoDate: String): String = isoDate.replace("-", "")

/** A compact "yyyy-MM-dd" from an IS0 timestamp, for grouping. */
internal fun isoDayOf(timestamp: String): String = timestamp.take(10)

internal fun parseIsoUtcMs(text: String): Long {
    val value = text.trim()
    if (value.length < 16) return 0L
    val year = value.substring(0, 4).toIntOrNull() ?: return 0L
    val month = value.substring(5, 7).toIntOrNull() ?: return 0L
    val day = value.substring(8, 10).toIntOrNull() ?: return 0L
    val hour = value.substring(11, 13).toIntOrNull() ?: 0
    val minute = value.substring(14, 16).toIntOrNull() ?: 0
    val second = if (value.length >= 19) value.substring(17, 19).toIntOrNull() ?: 0 else 0
    var offsetMinutes = 0
    if (value.endsWith("Z", ignoreCase = true)) {
        // UTC, no offset.
    } else if (value.length >= 25 && (value[19] == '+' || value[19] == '-')) {
        val sign = if (value[19] == '-') -1 else 1
        val offsetHours = value.substring(20, 22).toIntOrNull() ?: 0
        val offsetMins = value.substring(23, 25).toIntOrNull() ?: 0
        offsetMinutes = sign * (offsetHours * 60 + offsetMins)
    }
    // Days from the civil date (Howard Hinnant's algorithm), then the UTC offset.
    val y = if (month <= 2) year - 1 else year
    val era = (if (y >= 0) y else y - 399) / 400
    val yearOfEra = y - era * 400
    val monthIndex = (month + 9) % 12
    val dayOfYear = (153 * monthIndex + 2) / 5 + day - 1
    val dayOfEra = yearOfEra * 365 + yearOfEra / 4 - yearOfEra / 100 + dayOfYear
    val days = era * 146_097L + dayOfEra - 719_468L
    return ((days * 86_400L + hour * 3_600L + minute * 60L + second) - offsetMinutes * 60L) * 1_000L
}

/** Local "Today" / "Tomorrow" style label for a yyyy-MM-dd date. */
internal fun relativeDayLabel(isoDate: String, todayIso: String, shift: (String, Int) -> String): String {
    if (isoDate.isBlank()) return ""
    if (isoDate == todayIso) return "Today"
    if (isoDate == shift(todayIso, -1)) return "Yesterday"
    if (isoDate == shift(todayIso, 1)) return "Tomorrow"
    return SportsTime.dayLabel(isoDate)
}
