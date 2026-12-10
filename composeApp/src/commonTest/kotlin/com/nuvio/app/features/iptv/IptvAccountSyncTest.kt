package com.nuvio.app.features.iptv

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class IptvAccountSyncTest {
    private val json = Json { encodeDefaults = true }

    private val accountPlaylist = IptvPlaylist(
        id = "account-1",
        name = "Account IPTV",
        kind = IptvSourceKind.M3U,
        m3uUrl = "https://example.com/list.m3u",
        enabled = false,
    )

    @AfterTest
    fun resetStorage() {
        IptvStorage.loadState = { null }
        IptvStorage.saveState = {}
    }

    @Test
    fun accountPayloadRestoresThePlaylistsAndAnEmptyPayloadClearsThem() {
        var saved: String? = null
        IptvStorage.loadState = { null }
        IptvStorage.saveState = { payload -> saved = payload }
        IptvRepository.reloadForProfile()

        val payload = json.encodeToString(
            IptvPersistedState(
                playlists = listOf(accountPlaylist),
                epgSources = listOf(
                    IptvEpgSource(id = "guide-1", name = "Guide", url = "https://example.com/guide.xml"),
                ),
            ),
        )

        IptvRepository.applyAccountSetup(payload)

        assertEquals(listOf("Account IPTV"), IptvRepository.uiState.value.playlists.map { it.name })
        assertEquals(1, IptvRepository.uiState.value.epgSources.size)
        assertTrue(!saved.isNullOrBlank())

        // Both lists empty is an explicit clear from the account, so it must remove local sources.
        IptvRepository.applyAccountSetup("""{"playlists":[],"epgSources":[]}""")

        assertEquals(0, IptvRepository.uiState.value.playlists.size)
        assertEquals(0, IptvRepository.uiState.value.epgSources.size)
    }

    @Test
    fun partialPayloadsKeepTheLocalCopyOfTheMissingList() {
        IptvStorage.loadState = { null }
        IptvStorage.saveState = {}
        IptvRepository.reloadForProfile()
        IptvRepository.applyAccountSetup(
            json.encodeToString(
                IptvPersistedState(
                    playlists = listOf(accountPlaylist),
                    epgSources = listOf(
                        IptvEpgSource(id = "guide-1", name = "Guide A", url = "https://example.com/a.xml"),
                    ),
                ),
            ),
        )

        // Guides only: keep the playlists.
        IptvRepository.applyAccountSetup(
            json.encodeToString(
                IptvPersistedState(
                    epgSources = listOf(
                        IptvEpgSource(id = "guide-2", name = "Guide B", url = "https://example.com/b.xml"),
                    ),
                ),
            ),
        )
        assertEquals(listOf("Account IPTV"), IptvRepository.uiState.value.playlists.map { it.name })
        assertEquals(listOf("Guide B"), IptvRepository.uiState.value.epgSources.map { it.name })

        // Playlists only: keep the guides.
        IptvRepository.applyAccountSetup(
            json.encodeToString(
                IptvPersistedState(
                    playlists = listOf(accountPlaylist.copy(id = "account-2", name = "Account IPTV 2")),
                ),
            ),
        )
        assertEquals(listOf("Account IPTV 2"), IptvRepository.uiState.value.playlists.map { it.name })
        assertEquals(listOf("Guide B"), IptvRepository.uiState.value.epgSources.map { it.name })
    }
}
