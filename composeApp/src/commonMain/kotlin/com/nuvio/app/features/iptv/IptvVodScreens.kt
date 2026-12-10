package com.nuvio.app.features.iptv

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.NuvioAsyncImage
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.features.player.PlayerLaunch

private enum class IptvVodSort(val label: String) {
    NAME("Name"),
    YEAR("Year"),
    RATING("Rating"),
    ;

    fun next(): IptvVodSort = when (this) {
        NAME -> YEAR
        YEAR -> RATING
        RATING -> NAME
    }
}

/**
 * Movies or series: the account's VODStack library first, then the Xtream provider's own
 * catalogue. Both use the same category list, search box and poster grid.
 */
@Composable
internal fun VodPane(
    state: IptvUiState,
    kind: IptvVodKind,
    search: String,
    onSearch: (String) -> Unit,
) {
    val vodstack = state.vodstackSources.firstOrNull()
    var sourcePicked by remember(kind) { mutableStateOf(false) }
    var source by remember(kind) {
        mutableStateOf(if (vodstack != null) IptvVodSource.VODSTACK else IptvVodSource.PROVIDER)
    }
    // VODStack is the primary source: it is picked as soon as the account has it, unless the
    // user chose the IPTV provider themselves.
    LaunchedEffect(vodstack != null) {
        if (!sourcePicked) source = if (vodstack != null) IptvVodSource.VODSTACK else IptvVodSource.PROVIDER
    }
    LaunchedEffect(search, source, kind) {
        IptvRepository.searchVodStack(kind, if (source == IptvVodSource.VODSTACK) search else "")
    }

    val categories = state.vodCategories.filter { category ->
        category.kind == kind &&
            category.source == source &&
            (source == IptvVodSource.VODSTACK ||
                state.selectedPlaylistId == null ||
                category.playlistId == state.selectedPlaylistId)
    }
    // A category belongs to one source; changing the source filter must not leave a
    // category selected that the new source does not have.
    var category by remember(kind, state.selectedPlaylistId, source) { mutableStateOf<IptvVodCategory?>(null) }
    var sort by remember(kind) { mutableStateOf(IptvVodSort.NAME) }
    val scoped = state.vodItems.filter { item ->
        item.kind == kind &&
            item.source == source &&
            (source == IptvVodSource.VODSTACK ||
                state.selectedPlaylistId == null ||
                item.playlistId == state.selectedPlaylistId)
    }
    val selectedCategory = category
    val items = remember(scoped, selectedCategory, sort) {
        scoped
            .filter { item ->
                selectedCategory == null ||
                    (item.categoryId == selectedCategory.id && item.playlistId == selectedCategory.playlistId)
            }
            .sortedWith(
                when (sort) {
                    IptvVodSort.NAME -> compareBy { it.name.lowercase() }
                    IptvVodSort.YEAR -> compareByDescending<IptvVodItem> { it.year.orEmpty() }.thenBy { it.name.lowercase() }
                    IptvVodSort.RATING -> compareByDescending<IptvVodItem> { it.rating?.toDoubleOrNull() ?: 0.0 }
                        .thenBy { it.name.lowercase() }
                },
            )
    }
    val title = if (kind == IptvVodKind.MOVIE) "Movies" else "Series"

    Column(Modifier.fillMaxSize()) {
        if (vodstack != null) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                IptvModeButton(
                    label = vodstack.name,
                    selected = source == IptvVodSource.VODSTACK,
                    onClick = {
                        sourcePicked = true
                        source = IptvVodSource.VODSTACK
                    },
                )
                IptvModeButton(
                    label = "IPTV provider",
                    selected = source == IptvVodSource.PROVIDER,
                    onClick = {
                        sourcePicked = true
                        source = IptvVodSource.PROVIDER
                    },
                )
            }
        }
        Row(Modifier.weight(1f).fillMaxWidth()) {
        Column(Modifier.width(230.dp).fillMaxHeight()) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.nuvio.colors.textMuted,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            )
            LazyColumn(Modifier.fillMaxSize()) {
                item(key = "__all__") {
                    VodCategoryRow(
                        label = "All $title",
                        count = scoped.size,
                        selected = selectedCategory == null,
                        onClick = { category = null },
                    )
                }
                items(items = categories, key = { it.playlistId + it.id + it.name }) { categoryItem ->
                    VodCategoryRow(
                        label = categoryItem.name,
                        count = scoped.count {
                            it.categoryId == categoryItem.id && it.playlistId == categoryItem.playlistId
                        },
                        selected = selectedCategory?.let {
                            it.id == categoryItem.id && it.playlistId == categoryItem.playlistId
                        } == true,
                        onClick = { category = categoryItem },
                    )
                }
            }
        }
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f).fillMaxHeight()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = search,
                    onValueChange = onSearch,
                    modifier = Modifier.weight(1f),
                    singleLine = true,
                    placeholder = { Text("Search $title") },
                    leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                )
                Spacer(Modifier.width(10.dp))
                TextButton(onClick = { sort = sort.next() }) {
                    Text("Sort: ${sort.label}", color = MaterialTheme.nuvio.colors.textSecondary)
                }
            }
            Spacer(Modifier.height(12.dp))
            val query = search.trim()
            val searchMatches = remember(state.vodstackSearchItems, kind) {
                state.vodstackSearchItems.filter { it.kind == kind }
            }
            val visible = remember(items, searchMatches, query, source) {
                if (query.isEmpty()) {
                    items
                } else {
                    val local = items.filter { it.name.contains(query, ignoreCase = true) }
                    val remote = if (source == IptvVodSource.VODSTACK) {
                        searchMatches.filter { it.name.contains(query, ignoreCase = true) }
                    } else {
                        emptyList()
                    }
                    (remote + local).distinctBy { it.key }
                }
            }
            if (visible.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    if (source == IptvVodSource.VODSTACK && state.vodstackLoading) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(
                                modifier = Modifier.width(18.dp).height(18.dp),
                                strokeWidth = 2.dp,
                            )
                            Spacer(Modifier.width(10.dp))
                            Text(
                                text = "Loading VODStack…",
                                color = MaterialTheme.nuvio.colors.textMuted,
                            )
                        }
                    } else {
                        Text(
                            text = when {
                                query.isNotEmpty() -> "No $title match \"$query\"."
                                source == IptvVodSource.VODSTACK -> "VODStack has no $title yet."
                                else -> "Nothing here yet."
                            },
                            color = MaterialTheme.nuvio.colors.textMuted,
                        )
                    }
                }
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(150.dp),
                    modifier = Modifier.fillMaxSize(),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalArrangement = Arrangement.spacedBy(18.dp),
                ) {
                    items(items = visible, key = { it.key }) { item ->
                        IptvVodCard(item = item, onClick = { IptvRepository.openVodDetails(item) })
                    }
                }
            }
        }
    }
    }
}

@Composable
private fun VodCategoryRow(
    label: String,
    count: Int,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val tokens = MaterialTheme.nuvio
    Surface(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 2.dp),
        shape = RoundedCornerShape(10.dp),
        color = if (selected) tokens.colors.overlaySelected else Color.Transparent,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = label,
                modifier = Modifier.weight(1f),
                color = if (selected) tokens.colors.textPrimary else tokens.colors.textSecondary,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = count.toString(),
                style = MaterialTheme.typography.labelSmall,
                color = tokens.colors.textMuted,
            )
        }
    }
}

@Composable
private fun IptvVodCard(item: IptvVodItem, onClick: () -> Unit) {
    val tokens = MaterialTheme.nuvio
    Column(Modifier.clickable(onClick = onClick)) {
        Surface(
            modifier = Modifier.fillMaxWidth().aspectRatio(2f / 3f),
            shape = RoundedCornerShape(14.dp),
            color = tokens.colors.surfaceCard,
        ) {
            if (!item.logo.isNullOrBlank()) {
                NuvioAsyncImage(
                    model = item.logo,
                    contentDescription = item.name,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop,
                )
            } else {
                Box(contentAlignment = Alignment.Center) {
                    Text(
                        text = item.name.take(1).uppercase(),
                        style = MaterialTheme.typography.headlineMedium,
                        color = tokens.colors.textMuted,
                    )
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = item.name,
            style = MaterialTheme.typography.bodySmall,
            color = tokens.colors.textPrimary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        val meta = listOfNotNull(item.year, item.rating?.takeIf { it.isNotBlank() }?.let { "★ $it" })
        if (meta.isNotEmpty()) {
            Text(
                text = meta.joinToString(" • "),
                style = MaterialTheme.typography.labelSmall,
                color = tokens.colors.textMuted,
            )
        }
    }
}

/** Details for a movie or series; the overlay opens immediately and fills in as details load. */
@Composable
internal fun VodDetailsOverlay(
    details: IptvVodDetails,
    loading: Boolean,
    onClose: () -> Unit,
    onPlay: (PlayerLaunch) -> Unit,
) {
    val tokens = MaterialTheme.nuvio
    val item = details.item
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.6f)).clickable(onClick = onClose)) {
        Surface(
            modifier = Modifier
                .align(Alignment.Center)
                .fillMaxWidth(0.86f)
                .fillMaxHeight(0.9f)
                .pointerInput(Unit) { detectTapGestures { } },
            color = tokens.colors.surface,
            shape = RoundedCornerShape(22.dp),
        ) {
            Column(Modifier.fillMaxSize().padding(22.dp)) {
                Row(verticalAlignment = Alignment.Top) {
                    Surface(
                        modifier = Modifier.width(150.dp).aspectRatio(2f / 3f),
                        shape = RoundedCornerShape(14.dp),
                        color = tokens.colors.surfaceCard,
                    ) {
                        if (!item.logo.isNullOrBlank()) {
                            NuvioAsyncImage(
                                model = item.logo,
                                contentDescription = item.name,
                                modifier = Modifier.fillMaxSize(),
                                contentScale = ContentScale.Crop,
                            )
                        }
                    }
                    Spacer(Modifier.width(18.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = item.name,
                            style = MaterialTheme.typography.titleLarge,
                            color = tokens.colors.textPrimary,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis,
                        )
                        val meta = listOfNotNull(
                            item.year,
                            details.releaseDate,
                            details.duration,
                            item.rating?.takeIf { it.isNotBlank() }?.let { "★ $it" },
                        ).distinct()
                        if (meta.isNotEmpty()) {
                            Text(
                                text = meta.joinToString(" • "),
                                style = MaterialTheme.typography.labelMedium,
                                color = tokens.colors.textMuted,
                            )
                        }
                        if (!details.genres.isNullOrBlank()) {
                            Text(
                                text = details.genres,
                                style = MaterialTheme.typography.labelSmall,
                                color = tokens.colors.textSecondary,
                            )
                        }
                        Spacer(Modifier.height(12.dp))
                        if (item.kind == IptvVodKind.MOVIE) {
                            Button(onClick = { IptvRepository.requestVodPlayback(item, null, onPlay) }) {
                                Icon(Icons.Filled.PlayArrow, contentDescription = null)
                                Spacer(Modifier.width(6.dp))
                                Text("Watch movie")
                            }
                        }
                        if (!details.cast.isNullOrBlank()) {
                            Spacer(Modifier.height(12.dp))
                            Text(
                                text = "Cast: ${details.cast}",
                                style = MaterialTheme.typography.bodySmall,
                                color = tokens.colors.textSecondary,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        if (!details.director.isNullOrBlank()) {
                            Text(
                                text = "Director: ${details.director}",
                                style = MaterialTheme.typography.bodySmall,
                                color = tokens.colors.textSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    IconButton(onClick = onClose) {
                        Icon(Icons.Filled.Close, contentDescription = "Close", tint = tokens.colors.textMuted)
                    }
                }
                Spacer(Modifier.height(14.dp))
                if (loading) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(modifier = Modifier.width(18.dp).height(18.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(10.dp))
                        Text("Loading details…", color = tokens.colors.textMuted)
                    }
                    Spacer(Modifier.height(12.dp))
                }
                if (!details.plot.isNullOrBlank()) {
                    Text(
                        text = details.plot,
                        style = MaterialTheme.typography.bodyMedium,
                        color = tokens.colors.textSecondary,
                    )
                    Spacer(Modifier.height(14.dp))
                }
                if (!details.note.isNullOrBlank()) {
                    Text(
                        text = details.note,
                        style = MaterialTheme.typography.bodySmall,
                        color = tokens.colors.textMuted,
                    )
                    Spacer(Modifier.height(10.dp))
                }
                if (item.kind == IptvVodKind.SERIES) {
                    Text(
                        text = "Episodes",
                        style = MaterialTheme.typography.titleMedium,
                        color = tokens.colors.textPrimary,
                    )
                    Spacer(Modifier.height(8.dp))
                    LazyColumn(Modifier.fillMaxSize()) {
                        details.seasons.forEach { season ->
                            item(key = "season-${season.season}") {
                                Text(
                                    text = if (season.season > 0) "Season ${season.season}" else "Episodes",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = tokens.colors.accent,
                                    modifier = Modifier.padding(vertical = 6.dp),
                                )
                            }
                            items(items = season.episodes, key = { "${season.season}-${it.episode}-${it.externalId}" }) { episode ->
                                Surface(
                                    onClick = { IptvRepository.requestVodPlayback(item, episode, onPlay) },
                                    modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                                    shape = RoundedCornerShape(10.dp),
                                    color = tokens.colors.surfaceCard,
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(
                                            text = "E${episode.episode}",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = tokens.colors.textMuted,
                                            modifier = Modifier.width(44.dp),
                                        )
                                        Text(
                                            text = episode.title,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = tokens.colors.textPrimary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f),
                                        )
                                        Icon(
                                            imageVector = Icons.Filled.PlayArrow,
                                            contentDescription = "Play episode",
                                            tint = tokens.colors.accent,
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
}
