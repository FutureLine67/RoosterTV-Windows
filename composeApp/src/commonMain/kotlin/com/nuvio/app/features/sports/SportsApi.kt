package com.nuvio.app.features.sports

import com.nuvio.app.core.network.createApiHttpClient
import com.nuvio.app.core.network.readBoundedResponseBody
import io.ktor.client.plugins.timeout
import io.ktor.client.request.header
import io.ktor.client.request.prepareRequest
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.HttpMethod
import io.ktor.http.contentLength
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Scoreboards for the Rooster TV sports set. ESPN's public scoreboard feed is the
 * same source the Rooster TV edge uses, so a game here matches the games the web
 * and TV apps show. Nothing about the user's IPTV setup leaves this computer.
 */
internal object SportsApi {
    private const val BASE = "https://site.api.espn.com/apis/site/v2/sports/"
    private const val MAX_BYTES = 4 * 1024 * 1024

    private val client by lazy {
        createApiHttpClient().config {
            followRedirects = true
        }
    }

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
    }

    suspend fun loadScoreboard(league: SportsLeague, isoDate: String): List<SportsGame> {
        val date = league.dateParam(isoDate)
        val url = "$BASE${league.id}/scoreboard?dates=$date&limit=60"
        var statusCode = 0
        val body = client.prepareRequest(url) {
            method = HttpMethod.Get
            header("Accept", "application/json")
            header("User-Agent", "RoosterTV/1.0 (Windows)")
            timeout {
                requestTimeoutMillis = 20_000
                socketTimeoutMillis = 20_000
            }
        }.execute { response ->
            statusCode = response.status.value
            if (statusCode !in 200..299) {
                ""
            } else {
                readBoundedResponseBody(response.bodyAsChannel(), response.contentLength(), MAX_BYTES)
            }
        }
        if (statusCode !in 200..299) return emptyList()
        val root = runCatching { json.parseToJsonElement(body) as? JsonObject }.getOrNull() ?: return emptyList()
        val events = root["events"] as? JsonArray ?: return emptyList()
        return events.mapNotNull { element -> gameOf(element as? JsonObject ?: return@mapNotNull null, league) }
    }

    private fun gameOf(event: JsonObject, league: SportsLeague): SportsGame? {
        val id = event.text("id") ?: return null
        val competition = (event["competitions"] as? JsonArray)?.firstOrNull() as? JsonObject
        val competitors = (competition?.get("competitors") as? JsonArray) ?: emptyList()
        val teams = competitors.mapNotNull { row -> teamOf(row as? JsonObject ?: return@mapNotNull null) }
        val home = teams.firstOrNull { it.home } ?: teams.firstOrNull()
        val away = teams.firstOrNull { !it.home && it != home } ?: teams.getOrNull(1)
        val status = event["status"] as? JsonObject
        val statusType = status?.get("type") as? JsonObject
        val broadcasts = (competition?.get("broadcasts") as? JsonArray)
            ?.flatMap { entry ->
                val names = (entry as? JsonObject)?.get("names") as? JsonArray ?: emptyList()
                names.mapNotNull { (it as? JsonPrimitive)?.content }
            }
            .orEmpty()
            .distinct()
            .joinToString(", ")
        return SportsGame(
            id = id,
            league = league,
            name = event.text("name") ?: league.name,
            shortName = event.text("shortName") ?: event.text("name") ?: league.name,
            startMs = parseIsoUtcMs(event.text("date").orEmpty()),
            state = statusType?.text("state") ?: "pre",
            statusDetail = statusType?.text("detail") ?: "",
            statusShort = statusType?.text("shortDetail") ?: "",
            home = if (league.teamSport) home else null,
            away = if (league.teamSport) away else null,
            broadcasts = broadcasts,
        )
    }

    private fun teamOf(row: JsonObject): SportsTeam? {
        val team = row["team"] as? JsonObject ?: return null
        val records = (row["records"] as? JsonArray) ?: emptyList()
        val record = records
            .mapNotNull { it as? JsonObject }
            .firstOrNull { it.text("type") == "total" }
            ?.text("summary")
            ?: (records.firstOrNull() as? JsonObject)?.text("summary")
            .orEmpty()
        val name = team.text("displayName") ?: team.text("name") ?: return null
        return SportsTeam(
            id = team.text("id").orEmpty(),
            name = name,
            short = team.text("shortDisplayName") ?: name,
            abbr = team.text("abbreviation").orEmpty().uppercase(),
            logo = team.text("logo").orEmpty(),
            color = team.text("color")?.let { hexColor -> hexColor.toLongOrNull(16)?.let { 0xFF000000L or it } },
            score = row.text("score").orEmpty(),
            record = record,
            winner = (row["winner"] as? JsonPrimitive)?.content?.equals("true", true) == true,
            home = row.text("homeAway")?.equals("home", true) == true,
        )
    }

    private fun JsonObject.text(key: String): String? {
        val element: JsonElement = this[key] ?: return null
        if (element is JsonNull) return null
        val content = (element as? JsonPrimitive)?.content ?: return null
        return content.takeIf { it.isNotBlank() && !it.equals("null", true) }
    }
}
