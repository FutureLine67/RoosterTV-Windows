package com.nuvio.app.features.iptv

import com.nuvio.app.features.addons.AddonCatalog
import com.nuvio.app.features.addons.AddonExtraProperty
import com.nuvio.app.features.addons.AddonManifest
import com.nuvio.app.features.addons.AddonResource
import com.nuvio.app.features.addons.ManagedAddon
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class VodStackTest {
    private val json = Json { ignoreUnknownKeys = true }

    private fun vodStackManifest(
        id: String = "com.vodstack.addon",
        name: String = "VODStack",
        manifestUrl: String = "https://vod.example/addon/tok/manifest.json",
    ) = AddonManifest(
        id = id,
        name = name,
        description = "",
        version = "0.4.0",
        resources = listOf(AddonResource("catalog", listOf("movie", "series"))),
        types = listOf("movie", "series"),
        catalogs = listOf(
            AddonCatalog(type = "movie", id = "vodstack_1", name = "Movies"),
            AddonCatalog(type = "series", id = "vodstack_2", name = "Series"),
            AddonCatalog(
                type = "movie",
                id = "vodstack_search",
                name = "Movies",
                extra = listOf(AddonExtraProperty(name = "search", isRequired = true)),
            ),
        ),
        transportUrl = manifestUrl,
    )

    private fun otherManifest() = AddonManifest(
        id = "org.example.other",
        name = "Other add-on",
        description = "",
        version = "1.0.0",
        resources = listOf(AddonResource("catalog", listOf("movie"))),
        types = listOf("movie"),
        catalogs = listOf(AddonCatalog(type = "movie", id = "top", name = "Top")),
        transportUrl = "https://other.example/manifest.json",
    )

    @Test
    fun accountVodStackAddonIsTheOnlySourceAndSearchRowsAreSkipped() {
        val vodstack = vodStackManifest()
        val addons = listOf(
            ManagedAddon(manifestUrl = vodstack.transportUrl, manifest = vodStackManifest()),
            ManagedAddon(manifestUrl = otherManifest().transportUrl, manifest = otherManifest()),
            ManagedAddon(manifestUrl = "https://off.example/manifest.json", manifest = null, enabled = false),
        )

        val sources = vodStackSources(addons)

        assertEquals(1, sources.size)
        val source = sources.single()
        assertEquals("VODStack", source.name)
        assertEquals("https://vod.example/addon/tok", source.baseUrl)
        assertEquals(listOf("vodstack_1", "vodstack_2"), source.catalogs.map { it.id })
        assertEquals(listOf(IptvVodKind.MOVIE, IptvVodKind.SERIES), source.catalogs.map { it.kind })
    }

    @Test
    fun catalogMetasBecomeAccountTitlesWithAddonIds() {
        val manifest = vodStackManifest()
        val source = vodStackSources(
            listOf(ManagedAddon(manifestUrl = manifest.transportUrl, manifest = manifest)),
        ).single()
        val payload = """
            {"metas":[
              {"id":"tt1160419","type":"movie","name":"Dune","poster":"https://img/1.jpg","releaseInfo":"2021","description":"Plot A"},
              {"id":"tt1160419","type":"movie","name":"Dune","poster":"https://img/1.jpg"}
            ]}
        """.trimIndent()

        val items = vodStackItems(
            source = source,
            kind = IptvVodKind.MOVIE,
            catalogId = "vodstack_1",
            metas = parseMetas(json.parseToJsonElement(payload).jsonObject),
        )

        assertEquals(1, items.size)
        val item = items.single()
        assertEquals("Dune", item.name)
        assertEquals("tt1160419", item.externalId)
        assertEquals(IptvVodSource.VODSTACK, item.source)
        assertEquals("2021", item.year)
        assertEquals("Plot A", item.description)
        assertEquals(source.key, item.playlistId)
        assertTrue(item.key.contains("tt1160419"))
    }

    @Test
    fun addonVideosBecomeSeasonsWithVideoIds() {
        val payload = """
            {"meta":{"id":"vodstack:7","description":"Plot","videos":[
              {"id":"vodstack:7:ep:11:mp4","season":1,"episode":2,"title":"Two"},
              {"id":"vodstack:7:ep:10:mp4","season":1,"episode":1}
            ]}}
        """.trimIndent()
        val meta = json.parseToJsonElement(payload).jsonObject.getValue("meta").jsonObject

        val seasons = seasonsOf(parseVideos(meta))

        assertEquals(1, seasons.size)
        assertEquals(listOf(1, 2), seasons.single().episodes.map { it.episode })
        assertEquals("vodstack:7:ep:11:mp4", seasons.single().episodes[1].externalId)
        assertEquals("Episode 1", seasons.single().episodes[0].title)
    }
}
