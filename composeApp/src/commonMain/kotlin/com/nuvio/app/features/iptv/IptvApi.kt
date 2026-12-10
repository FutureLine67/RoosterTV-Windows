package com.nuvio.app.features.iptv

import com.nuvio.app.core.network.createApiHttpClient
import com.nuvio.app.core.network.readBoundedResponseBody
import io.ktor.client.plugins.compression.ContentEncoding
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

internal class IptvHttpException(val statusCode: Int, message: String) : Exception(message)

internal data class XtreamAccountInfo(
    val status: String,
    val expiresAtMs: Long,
    val maxConnections: Int,
    val activeConnections: Int,
)

/** Everything one playlist produced in a refresh. */
internal data class PlaylistBundle(
    val account: XtreamAccountInfo? = null,
    val channels: List<IptvChannel> = emptyList(),
    val vodCategories: List<IptvVodCategory> = emptyList(),
    val vodItems: List<IptvVodItem> = emptyList(),
)

internal data class GuideBundle(
    val programmes: Map<String, List<IptvProgramme>>,
)

internal data class SeriesInfo(
    val seasons: List<IptvSeason>,
    val plot: String?,
    val cast: String?,
    val director: String?,
    val genres: String?,
    val releaseDate: String?,
    val duration: String?,
)

/** Xtream Codes, M3U and XMLTV access for the IPTV feature. */
internal object IptvApi {
    private const val DEFAULT_USER_AGENT = "RoosterTV/1.0 (Desktop)"
    private const val MAX_CATALOG_BYTES = 48 * 1024 * 1024
    private const val MAX_GUIDE_BYTES = 64 * 1024 * 1024
    private const val MAX_GUIDE_PROGRAMMES_PER_CHANNEL = 240

    // The shared client does not follow redirects for the app's API calls. IPTV panels and CDNs
    // routinely redirect (http -> https, mirror selection) and serve gzip guides, so the feature
    // gets its own configured client rather than changing every upstream request.
    private val client by lazy {
        createApiHttpClient().config {
            followRedirects = true
            install(ContentEncoding) {
                gzip()
                deflate()
            }
        }
    }
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
    }

    // ----- public loads ----------------------------------------------------------------

    suspend fun loadPlaylist(playlist: IptvPlaylist): PlaylistBundle =
        if (playlist.isXtream) loadXtream(playlist) else loadM3u(playlist)

    suspend fun loadGuide(
        url: String,
        allowedChannelIds: Set<String>,
        userAgent: String = "",
    ): GuideBundle {
        if (allowedChannelIds.isEmpty()) return GuideBundle(emptyMap())
        val text = fetchText(url, userAgent, MAX_GUIDE_BYTES)
        return parseXmltv(text, allowedChannelIds)
    }

    suspend fun seriesInfo(playlist: IptvPlaylist, seriesId: Long): SeriesInfo {
        val text = fetchText(
            playlist.apiUrl("&action=get_series_info&series_id=$seriesId"),
            "",
            MAX_CATALOG_BYTES,
        )
        val root = runCatching { json.parseToJsonElement(text) }.getOrNull() as? JsonObject
            ?: throw IptvHttpException(0, "The provider returned an unexpected series response.")
        val info = root["info"] as? JsonObject
        val episodes = root["episodes"] as? JsonObject
        val seasons = buildList {
            val bySeason = episodes?.entries?.mapNotNull { (seasonKey, element) ->
                val seasonNumber = seasonKey.toIntOrNull() ?: return@mapNotNull null
                val rows = element as? JsonArray ?: return@mapNotNull null
                val parsed = rows.mapNotNull { row ->
                    val obj = row as? JsonObject ?: return@mapNotNull null
                    val episodeInfo = obj["info"] as? JsonObject
                    IptvEpisode(
                        id = obj.text("id")?.toLongOrNull() ?: 0L,
                        season = obj.text("season")?.toIntOrNull() ?: seasonNumber,
                        episode = obj.text("episode_num")?.toIntOrNull() ?: 0,
                        title = obj.text("title")?.takeIf { it.isNotBlank() }
                            ?: episodeInfo?.text("name").orEmpty()
                            .takeIf { it.isNotBlank() }
                            ?: "Episode ${obj.text("episode_num") ?: "?"}",
                        containerExtension = obj.text("container_extension")
                            ?: episodeInfo?.text("container_extension")
                            ?: "mp4",
                    )
                }.filter { it.id > 0L }
                if (parsed.isEmpty()) null else IptvSeason(seasonNumber, parsed)
            }.orEmpty()
            addAll(bySeason.sortedBy { it.season })
        }
        return SeriesInfo(
            seasons = seasons,
            plot = info?.text("plot"),
            cast = info?.text("cast"),
            director = info?.text("director"),
            genres = info?.text("genre") ?: info?.text("genres"),
            releaseDate = info?.text("releaseDate") ?: info?.text("releasedate") ?: info?.text("release_date"),
            duration = info?.text("duration") ?: info?.text("episode_run_time"),
        )
    }

    suspend fun movieInfo(playlist: IptvPlaylist, movieId: Long): SeriesInfo {
        val text = fetchText(
            playlist.apiUrl("&action=get_vod_info&vod_id=$movieId"),
            "",
            MAX_CATALOG_BYTES,
        )
        val root = runCatching { json.parseToJsonElement(text) }.getOrNull() as? JsonObject
        val info = root?.get("info") as? JsonObject
        return SeriesInfo(
            seasons = emptyList(),
            plot = info?.text("plot") ?: info?.text("description"),
            cast = info?.text("cast") ?: info?.text("actors"),
            director = info?.text("director"),
            genres = info?.text("genre") ?: info?.text("genres"),
            releaseDate = info?.text("releasedate") ?: info?.text("releaseDate") ?: info?.text("release_date"),
            duration = info?.text("duration"),
        )
    }

    // ----- Xtream ----------------------------------------------------------------------

    private suspend fun loadXtream(playlist: IptvPlaylist): PlaylistBundle {
        val account = xtreamLogin(playlist)
        val channels = mutableListOf<IptvChannel>()
        val vodCategories = mutableListOf<IptvVodCategory>()
        val vodItems = mutableListOf<IptvVodItem>()

        if (playlist.importLive) {
            val categoryNames = xtreamObjectArray(playlist, "&action=get_live_categories")
                .mapNotNull { row ->
                    val id = row.text("category_id") ?: return@mapNotNull null
                    id to (row.text("category_name") ?: "Uncategorized")
                }
                .toMap()
            var number = 0
            xtreamObjectArray(playlist, "&action=get_live_streams").forEach { row ->
                val streamId = row.text("stream_id")?.toLongOrNull() ?: return@forEach
                val groupId = row.text("category_id").orEmpty()
                val groupName = categoryNames[groupId] ?: "Other"
                number += 1
                channels += IptvChannel(
                    playlistId = playlist.id,
                    playlistName = playlist.name,
                    streamId = streamId,
                    name = row.text("name") ?: "Channel $streamId",
                    logo = row.text("stream_icon"),
                    groupId = groupId,
                    groupName = groupName,
                    number = row.text("num")?.toIntOrNull()?.takeIf { it > 0 } ?: number,
                    epgChannelId = row.text("epg_channel_id"),
                )
            }
        }

        if (playlist.importVod) {
            val movieCategoryNames = xtreamObjectArray(playlist, "&action=get_vod_categories")
                .mapNotNull { row ->
                    val id = row.text("category_id") ?: return@mapNotNull null
                    id to (row.text("category_name") ?: "Movies")
                }
                .toMap()
            xtreamObjectArray(playlist, "&action=get_vod_streams").forEach { row ->
                val id = row.text("stream_id")?.toLongOrNull()
                    ?: row.text("vod_id")?.toLongOrNull()
                    ?: return@forEach
                val categoryId = row.text("category_id").orEmpty()
                val categoryName = movieCategoryNames[categoryId] ?: "Movies"
                vodItems += IptvVodItem(
                    playlistId = playlist.id,
                    playlistName = playlist.name,
                    categoryId = categoryId.ifBlank { "other" },
                    kind = IptvVodKind.MOVIE,
                    id = id,
                    name = row.text("name") ?: "Movie $id",
                    logo = row.text("stream_icon"),
                    year = row.text("year")?.takeIf { it.length >= 4 }?.take(4),
                    rating = row.text("rating") ?: row.text("rating_5based"),
                    containerExtension = row.text("container_extension") ?: "mp4",
                )
                if (vodCategories.none { it.id == categoryId && it.kind == IptvVodKind.MOVIE }) {
                    vodCategories += IptvVodCategory(
                        id = categoryId.ifBlank { "other" },
                        name = categoryName,
                        kind = IptvVodKind.MOVIE,
                        playlistId = playlist.id,
                        playlistName = playlist.name,
                    )
                }
            }

            val seriesCategoryNames = xtreamObjectArray(playlist, "&action=get_series_categories")
                .mapNotNull { row ->
                    val id = row.text("category_id") ?: return@mapNotNull null
                    id to (row.text("category_name") ?: "Series")
                }
                .toMap()
            xtreamObjectArray(playlist, "&action=get_series").forEach { row ->
                val id = row.text("series_id")?.toLongOrNull() ?: return@forEach
                val categoryId = row.text("category_id").orEmpty()
                val categoryName = seriesCategoryNames[categoryId] ?: "Series"
                val releaseDate = row.text("releaseDate") ?: row.text("release_date")
                vodItems += IptvVodItem(
                    playlistId = playlist.id,
                    playlistName = playlist.name,
                    categoryId = categoryId.ifBlank { "other" },
                    kind = IptvVodKind.SERIES,
                    id = id,
                    name = row.text("name") ?: "Series $id",
                    logo = row.text("cover"),
                    year = releaseDate?.take(4)?.takeIf { it.length == 4 },
                    rating = row.text("rating") ?: row.text("rating_5based"),
                    containerExtension = "mp4",
                )
                if (vodCategories.none { it.id == categoryId && it.kind == IptvVodKind.SERIES }) {
                    vodCategories += IptvVodCategory(
                        id = categoryId.ifBlank { "other" },
                        name = categoryName,
                        kind = IptvVodKind.SERIES,
                        playlistId = playlist.id,
                        playlistName = playlist.name,
                    )
                }
            }
        }

        return PlaylistBundle(
            account = account,
            channels = channels,
            vodCategories = vodCategories,
            vodItems = vodItems,
        )
    }

    private suspend fun xtreamLogin(playlist: IptvPlaylist): XtreamAccountInfo {
        val text = fetchText(playlist.apiUrl(), "", MAX_CATALOG_BYTES)
        val root = runCatching { json.parseToJsonElement(text) }.getOrNull() as? JsonObject
            ?: throw IptvHttpException(0, "The provider did not answer like an Xtream panel.")
        val userInfo = root["user_info"] as? JsonObject
            ?: throw IptvHttpException(0, "The provider did not return the account details.")
        if (userInfo.text("auth") == "0") {
            throw IptvHttpException(0, "The provider rejected the username or password.")
        }
        val status = userInfo.text("status").orEmpty()
        if (status.lowercase() in setOf("expired", "disabled", "banned", "inactive", "suspended")) {
            throw IptvHttpException(0, "The account is $status.")
        }
        val expirySeconds = userInfo.text("exp_date")?.toLongOrNull() ?: 0L
        return XtreamAccountInfo(
            status = status,
            expiresAtMs = if (expirySeconds > 0L) expirySeconds * 1000L else 0L,
            maxConnections = userInfo.text("max_connections")?.toIntOrNull() ?: 0,
            activeConnections = userInfo.text("active_cons")?.toIntOrNull() ?: 0,
        )
    }

    private suspend fun xtreamObjectArray(playlist: IptvPlaylist, action: String): List<JsonObject> {
        val text = fetchText(playlist.apiUrl(action), "", MAX_CATALOG_BYTES)
        if (text.isBlank()) return emptyList()
        val element = runCatching { json.parseToJsonElement(text) }.getOrNull()
        return when (element) {
            is JsonArray -> element.mapNotNull { it as? JsonObject }
            is JsonObject -> listOf(element)
            else -> emptyList()
        }
    }

    // ----- M3U -------------------------------------------------------------------------

    private suspend fun loadM3u(playlist: IptvPlaylist): PlaylistBundle {
        val text = fetchText(playlist.m3uUrl, playlist.userAgent, MAX_CATALOG_BYTES)
        return parseM3u(playlist, text)
    }

    internal fun parseM3u(playlist: IptvPlaylist, text: String): PlaylistBundle {
        val channels = mutableListOf<IptvChannel>()
        val vodItems = mutableListOf<IptvVodItem>()
        val vodCategories = mutableListOf<IptvVodCategory>()
        var pending: ExtInf? = null
        var fallbackNumber = 0

        fun categoryFor(group: String, kind: IptvVodKind): IptvVodCategory {
            val id = "m3u:${playlist.id}:${kind.name.lowercase()}:${group.lowercase()}"
            return vodCategories.firstOrNull { it.id == id }
                ?: IptvVodCategory(id, group, kind, playlist.id, playlist.name).also { vodCategories += it }
        }

        text.lineSequence().forEach { rawLine ->
            val line = rawLine.trim()
            if (line.isEmpty()) return@forEach
            if (line.startsWith("#EXTINF", ignoreCase = true)) {
                pending = parseExtInf(line)
                return@forEach
            }
            if (line.startsWith("#")) return@forEach
            val info = pending ?: return@forEach
            pending = null
            fallbackNumber += 1
            val lower = line.lowercase()
            val isSeries = "/series/" in lower || "series/" in lower
            val isMovie = "/movie/" in lower || "movie/" in lower
            if (playlist.importVod && (isSeries || isMovie)) {
                val kind = if (isSeries) IptvVodKind.SERIES else IptvVodKind.MOVIE
                val group = info.groupName.ifBlank { if (isSeries) "Series" else "Movies" }
                val category = categoryFor(group, kind)
                vodItems += IptvVodItem(
                    playlistId = playlist.id,
                    playlistName = playlist.name,
                    categoryId = category.id,
                    kind = kind,
                    id = stableUrlId(line),
                    name = info.name.ifBlank { "Untitled" },
                    logo = info.logo,
                    containerExtension = line.substringAfterLast('.', "").substringBefore('?').take(6),
                    directUrl = line,
                )
                return@forEach
            }
            if (!playlist.importLive) return@forEach
            val groupName = info.groupName.ifBlank { "Uncategorized" }
            channels += IptvChannel(
                playlistId = playlist.id,
                playlistName = playlist.name,
                streamId = stableUrlId(line),
                name = info.name.ifBlank { "Channel $fallbackNumber" },
                logo = info.logo,
                                    groupId = "m3u:${groupName.lowercase()}",
                    groupName = groupName,
                    number = info.channelNumber ?: fallbackNumber,
                    epgChannelId = info.tvgId,
                    directUrl = line,
                )
        }

        return PlaylistBundle(
            channels = channels,
            vodCategories = vodCategories.sortedBy { it.name.lowercase() },
            vodItems = vodItems,
        )
    }

    private data class ExtInf(
        val name: String,
        val groupName: String,
        val logo: String?,
        val tvgId: String?,
        val channelNumber: Int?,
    )

    private fun parseExtInf(line: String): ExtInf {
        val comma = line.lastIndexOf(',')
        val name = if (comma >= 0) line.substring(comma + 1).trim() else ""
        val attributes = if (comma >= 0) line.substring(0, comma) else line
        return ExtInf(
            name = name,
            groupName = attribute(attributes, "group-title").orEmpty(),
            logo = attribute(attributes, "tvg-logo")?.takeIf { it.isNotBlank() },
            tvgId = attribute(attributes, "tvg-id")?.takeIf { it.isNotBlank() },
            channelNumber = attribute(attributes, "tvg-chno")?.toIntOrNull()
                ?: attribute(attributes, "channel-number")?.toIntOrNull(),
        )
    }

    /** A stable id for a playlist link (its own numeric id when the link has one). */
    private fun stableUrlId(url: String): Long {
        val tail = url.substringBefore('?').trimEnd('/').substringAfterLast('/').substringBefore('.')
        val numeric = tail.toLongOrNull()
        if (numeric != null) return numeric
        val hash = url.hashCode().toLong()
        return (hash and 0x7FFF_FFFFL) + 1L
    }

    private fun attribute(tag: String, name: String): String? {
        val token = "$name="
        var index = tag.indexOf(token, ignoreCase = true)
        while (index >= 0) {
            val before = tag.getOrNull(index - 1)
            if (before == null || !before.isLetterOrDigit()) {
                var cursor = index + token.length
                while (tag.getOrNull(cursor) == ' ') cursor++
                val quote = tag.getOrNull(cursor)
                if (quote == '"' || quote == '\'') {
                    val end = tag.indexOf(quote, cursor + 1)
                    if (end > cursor) return decodeXmlEntities(tag.substring(cursor + 1, end))
                } else {
                    val end = tag.indexOf(' ', cursor)
                    val stop = if (end < 0) tag.length else end
                    return decodeXmlEntities(tag.substring(cursor, stop))
                }
            }
            index = tag.indexOf(token, index + token.length, ignoreCase = true)
        }
        return null
    }

    // ----- XMLTV -----------------------------------------------------------------------

    internal fun parseXmltv(xml: String, allowedChannelIds: Set<String>): GuideBundle {
        val programmes = HashMap<String, MutableList<IptvProgramme>>()
        var index = 0
        var count = 0
        while (index < xml.length) {
            val open = xml.indexOf("<programme", index)
            if (open < 0) break
            val tagEnd = xml.indexOf('>', open)
            if (tagEnd < 0) break
            val close = xml.indexOf("</programme>", tagEnd)
            if (close < 0) break
            val openTag = xml.substring(open, tagEnd + 1)
            val channelId = attribute(openTag, "channel")
            val start = attribute(openTag, "start")
            val stop = attribute(openTag, "stop")
            if (!channelId.isNullOrBlank() && channelId in allowedChannelIds && start != null && stop != null) {
                val startMs = parseXmltvTime(start) ?: 0L
                val stopMs = parseXmltvTime(stop) ?: 0L
                if (startMs > 0L && stopMs > startMs) {
                    val inner = xml.substring(tagEnd + 1, close)
                    val title = elementText(inner, "title")?.ifBlank { null } ?: "No information"
                    val description = elementText(inner, "desc")?.ifBlank { null }
                    val list = programmes.getOrPut(channelId) { ArrayList() }
                    if (list.size < MAX_GUIDE_PROGRAMMES_PER_CHANNEL) {
                        list += IptvProgramme(startMs, stopMs, title, description)
                        count += 1
                    }
                }
            }
            index = close + "</programme>".length
        }
        val sorted = programmes.mapValues { (_, list) ->
            list.sortedBy { it.startMs }
        }
        return GuideBundle(sorted)
    }

    private fun elementText(xml: String, tag: String): String? {
        val open = xml.indexOf("<$tag")
        if (open < 0) return null
        val tagEnd = xml.indexOf('>', open)
        if (tagEnd < 0) return null
        if (xml.getOrNull(tagEnd - 1) == '/') return ""
        val close = xml.indexOf("</$tag>", tagEnd)
        if (close < 0) return null
        return decodeXmlEntities(xml.substring(tagEnd + 1, close)).trim()
    }

    private fun parseXmltvTime(raw: String): Long? {
        val digits = raw.take(14)
        if (digits.length < 12 || !digits.all { it.isDigit() }) return null
        val year = digits.substring(0, 4).toIntOrNull() ?: return null
        val month = digits.substring(4, 6).toIntOrNull() ?: return null
        val day = digits.substring(6, 8).toIntOrNull() ?: return null
        val hour = digits.substring(8, 10).toIntOrNull() ?: 0
        val minute = digits.substring(10, 12).toIntOrNull() ?: 0
        val second = digits.substring(12, 14).toIntOrNull() ?: 0
        if (month !in 1..12 || day !in 1..31 || hour !in 0..23 || minute !in 0..59) return null
        var epochMs = daysFromCivil(year, month, day) * 86_400_000L +
            hour * 3_600_000L + minute * 60_000L + second * 1000L
        val offset = raw.substring(14).trim()
        if (offset.length >= 5) {
            val sign = if (offset[0] == '-') -1L else 1L
            val offsetHours = offset.substring(1, 3).toIntOrNull() ?: 0
            val offsetMinutes = offset.substring(3, 5).toIntOrNull() ?: 0
            epochMs -= sign * (offsetHours * 3_600_000L + offsetMinutes * 60_000L)
        }
        return epochMs
    }

    /** Days since 1970-01-01 for a civil date (Howard Hinnant's algorithm). */
    private fun daysFromCivil(year: Int, month: Int, day: Int): Long {
        val y = if (month <= 2) year - 1 else year
        val era = (if (y >= 0) y else y - 399) / 400
        val yoe = y - era * 400
        val doy = (153 * (if (month > 2) month - 3 else month + 9) + 2) / 5 + day - 1
        val doe = yoe * 365 + yoe / 4 - yoe / 100 + doy
        return era * 146_097L + doe - 719_468L
    }

    private fun decodeXmlEntities(value: String): String {
        if ('&' !in value) return value
        val out = StringBuilder(value.length)
        var index = 0
        while (index < value.length) {
            val char = value[index]
            if (char != '&') {
                out.append(char)
                index += 1
                continue
            }
            val end = value.indexOf(';', index + 1)
            if (end < 0 || end - index > 10) {
                out.append(char)
                index += 1
                continue
            }
            val entity = value.substring(index + 1, end)
            val replacement = when {
                entity == "amp" -> "&"
                entity == "lt" -> "<"
                entity == "gt" -> ">"
                entity == "quot" -> "\""
                entity == "apos" -> "'"
                entity.startsWith("#x") || entity.startsWith("#X") ->
                    entity.substring(2).toIntOrNull(16)?.let(::codePoint)
                entity.startsWith("#") ->
                    entity.substring(1).toIntOrNull()?.let(::codePoint)
                else -> null
            }
            if (replacement == null) {
                out.append(char)
                index += 1
            } else {
                out.append(replacement)
                index = end + 1
            }
        }
        return out.toString()
    }

    private fun codePoint(value: Int): String? =
        if (value in 0..0x10FFFF && (value < 0xD800 || value > 0xDFFF)) {
            value.toChar().toString()
        } else {
            null
        }

    // ----- HTTP ------------------------------------------------------------------------

    private suspend fun fetchText(url: String, userAgent: String, maxBytes: Int): String {
        if (url.isBlank()) throw IptvHttpException(0, "The link is empty.")
        var statusCode = 0
        val body = client.prepareRequest(url) {
            method = HttpMethod.Get
            header("Accept", "*/*")
            header("User-Agent", userAgent.ifBlank { DEFAULT_USER_AGENT })
            // Large M3U playlists and XMLTV guides regularly take longer than the API default.
            timeout {
                requestTimeoutMillis = 180_000
                socketTimeoutMillis = 180_000
            }
        }.execute { response ->
            statusCode = response.status.value
            if (statusCode !in 200..299) {
                ""
            } else {
                readBoundedResponseBody(response.bodyAsChannel(), response.contentLength(), maxBytes)
            }
        }
        if (statusCode !in 200..299) {
            throw IptvHttpException(statusCode, "The provider answered HTTP $statusCode.")
        }
        return body
    }

    // ----- JSON helpers ----------------------------------------------------------------

    private fun JsonObject.text(key: String): String? {
        val element: JsonElement = this[key] ?: return null
        if (element is JsonNull) return null
        return (element as? JsonPrimitive)?.content?.takeIf { it.isNotBlank() && !it.equals("null", true) }
    }
}
