package com.nuvio.app.features.iptv

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nuvio.app.core.ui.NuvioAsyncImage
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.features.player.PlayerLaunch

private const val GUIDE_WINDOW_MINUTES = 180
private const val GUIDE_SLOT_MS = 30L * 60L * 1000L

/** A programme the user picked in the grid. It is kept with its channel so a channel
 * change cannot show the wrong show in the hero. */
private data class GuideFocus(
    val channelKey: String,
    val programme: IptvProgramme,
)

/**
 * The desktop guide from the Live TV screenshot: a channel column on the left and a
 * three-hour programme grid on the right, with the selected channel and its current show
 * in a header card. It uses the same [IptvRepository] sources and XMLTV guide as before.
 */
@Composable
internal fun IptvLiveGuidePane(
    state: IptvUiState,
    nowMs: Long,
    onPlay: (PlayerLaunch) -> Unit,
    onSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var search by remember { mutableStateOf("") }
    var focused by remember { mutableStateOf<GuideFocus?>(null) }
    val tokens = MaterialTheme.nuvio
    val channels = remember(
        state.channels,
        state.hiddenChannels,
        state.hiddenGroups,
        state.selectedGroupId,
        state.selectedPlaylistId,
        search,
    ) {
        state.channelsIn(state.selectedGroupId, state.selectedPlaylistId)
            .filter { channel ->
                search.isBlank() || channel.name.contains(search, ignoreCase = true) ||
                    channel.groupName.contains(search, ignoreCase = true)
            }
    }
    val selected = channels.firstOrNull { it.key == state.selectedChannelKey }
        ?: channels.firstOrNull()
    val focusedProgramme = focused
        ?.takeIf { focus -> focus.channelKey == selected?.key }
        ?.programme
    val windowStart = remember(nowMs) {
        ((nowMs - GUIDE_SLOT_MS / 2) / GUIDE_SLOT_MS) * GUIDE_SLOT_MS
    }
    val minuteWidth = 180.dp
    val nameWidth = 248.dp

    Column(modifier.fillMaxSize()) {
        GuideToolbar(
            state = state,
            search = search,
            onSearch = { search = it },
            onRefresh = { IptvRepository.refreshAll() },
            onSettings = onSettings,
            onAllSources = { IptvRepository.selectPlaylistFilter(null) },
            onSource = IptvRepository::selectPlaylistFilter,
            onGroup = IptvRepository::selectGroup,
        )
        Spacer(Modifier.height(12.dp))
        GuideHero(
            state = state,
            channel = selected,
            focusedProgramme = focusedProgramme,
            nowMs = nowMs,
            onPlay = onPlay,
        )
        Spacer(Modifier.height(12.dp))

        BoxWithConstraints(Modifier.fillMaxSize()) {
            // Pull the timeline in so the whole three-hour window fits the window width.
            val availableWidth = (maxWidth - nameWidth).coerceAtLeast(240.dp)
            val pxPerMinute = availableWidth / GUIDE_WINDOW_MINUTES.toFloat()
            val cellWidth = pxPerMinute * 30f
            Column(Modifier.fillMaxSize()) {
                Row(
                    modifier = Modifier.fillMaxWidth().height(28.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.width(nameWidth)) {
                        Text(
                            text = "Channel",
                            style = MaterialTheme.typography.labelSmall,
                            color = tokens.colors.textMuted,
                            modifier = Modifier.padding(start = 8.dp),
                        )
                    }
                    Row(Modifier.width(availableWidth)) {
                        repeat(6) { index ->
                            Box(Modifier.width(cellWidth).fillMaxHeight()) {
                                Text(
                                    text = IptvTime.clock(windowStart + index * GUIDE_SLOT_MS),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (index == 0) tokens.colors.textSecondary else tokens.colors.textMuted,
                                    modifier = Modifier.padding(start = 6.dp),
                                )
                            }
                        }
                    }
                }
                Box(
                    Modifier.fillMaxWidth().height(1.dp).background(tokens.colors.borderSubtle),
                )
                if (channels.isEmpty()) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(
                            text = if (state.refreshing) "Loading the guide…" else "No channels in this group.",
                            color = tokens.colors.textMuted,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                } else {
                    LazyColumn(Modifier.fillMaxSize()) {
                        itemsIndexed(channels, key = { _, channel -> channel.key }) { index, channel ->
                            GuideChannelRow(
                                state = state,
                                channel = channel,
                                channelNumber = channel.number.takeIf { it > 0 } ?: (index + 1),
                                nowMs = nowMs,
                                windowStart = windowStart,
                                minuteWidth = pxPerMinute,
                                nameWidth = nameWidth,
                                gridWidth = availableWidth,
                                selected = channel.key == state.selectedChannelKey,
                                focusedProgramme = focusedProgramme.takeIf { channel.key == selected?.key },
                                onSelect = { IptvRepository.selectChannel(channel) },
                                onFocusProgramme = { programme ->
                                    IptvRepository.selectChannel(channel)
                                    focused = GuideFocus(channel.key, programme)
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun GuideToolbar(
    state: IptvUiState,
    search: String,
    onSearch: (String) -> Unit,
    onRefresh: () -> Unit,
    onSettings: () -> Unit,
    onAllSources: () -> Unit,
    onSource: (String?) -> Unit,
    onGroup: (String) -> Unit,
) {
    val tokens = MaterialTheme.nuvio
    var sourceMenu by remember { mutableStateOf(false) }
    var groupMenu by remember { mutableStateOf(false) }
    val sourceName = state.playlists.firstOrNull { it.id == state.selectedPlaylistId }?.name ?: "All sources"
    val groupName = state.groups.firstOrNull { it.id == state.selectedGroupId }?.name
        ?: when (state.selectedGroupId) {
            IptvGroup.FAVORITES -> "Favorites"
            IptvGroup.RECENT -> "Recently played"
            else -> "All channels"
        }

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box {
            TextButton(onClick = { sourceMenu = true }) {
                Text(sourceName, color = tokens.colors.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(" ▾", color = tokens.colors.textMuted)
            }
            DropdownMenu(expanded = sourceMenu, onDismissRequest = { sourceMenu = false }) {
                DropdownMenuItem(
                    text = { Text("All sources") },
                    onClick = {
                        sourceMenu = false
                        onAllSources()
                    },
                )
                state.playlists.forEach { playlist ->
                    DropdownMenuItem(
                        text = { Text(playlist.name) },
                        onClick = {
                            sourceMenu = false
                            onSource(playlist.id)
                        },
                    )
                }
            }
        }
        Box {
            TextButton(onClick = { groupMenu = true }) {
                Text(groupName, color = tokens.colors.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(" ▾", color = tokens.colors.textMuted)
            }
            DropdownMenu(expanded = groupMenu, onDismissRequest = { groupMenu = false }) {
                DropdownMenuItem(
                    text = { Text("All channels") },
                    onClick = {
                        groupMenu = false
                        onGroup(IptvGroup.ALL)
                    },
                )
                if (state.favorites.isNotEmpty()) {
                    DropdownMenuItem(
                        text = { Text("Favorites") },
                        onClick = {
                            groupMenu = false
                            onGroup(IptvGroup.FAVORITES)
                        },
                    )
                }
                state.groups.forEach { group ->
                    DropdownMenuItem(
                        text = { Text(group.name) },
                        onClick = {
                            groupMenu = false
                            onGroup(group.id)
                        },
                    )
                }
            }
        }
        OutlinedTextField(
            value = search,
            onValueChange = onSearch,
            modifier = Modifier.weight(1f).height(42.dp),
            singleLine = true,
            textStyle = MaterialTheme.typography.bodySmall,
            placeholder = { Text("Search channels", style = MaterialTheme.typography.bodySmall) },
            leadingIcon = {
                Icon(Icons.Filled.Search, contentDescription = null, modifier = Modifier.size(18.dp))
            },
        )
        IconButton(onClick = onRefresh, enabled = !state.refreshing) {
            if (state.refreshing) {
                CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
            } else {
                Icon(Icons.Filled.Refresh, contentDescription = "Refresh", tint = tokens.colors.textMuted)
            }
        }
        IconButton(onClick = onSettings) {
            Icon(Icons.Filled.Settings, contentDescription = "Live TV settings", tint = tokens.colors.textMuted)
        }
    }
}

@Composable
private fun GuideHero(
    state: IptvUiState,
    channel: IptvChannel?,
    focusedProgramme: IptvProgramme?,
    nowMs: Long,
    onPlay: (PlayerLaunch) -> Unit,
) {
    val tokens = MaterialTheme.nuvio
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = tokens.colors.surfaceCard,
    ) {
        if (channel == null) {
            Box(Modifier.fillMaxWidth().height(132.dp), contentAlignment = Alignment.Center) {
                Text(
                    text = "Pick a channel to see its programme guide.",
                    color = tokens.colors.textMuted,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            return@Surface
        }
        val (current, next) = state.nowAndNext(channel, nowMs)
        val shown = focusedProgramme ?: current
        val launch = IptvRepository.channelLaunch(channel)
        Row(
            modifier = Modifier.fillMaxWidth().padding(18.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            GuideChannelLogo(channel, 92.dp)
            Spacer(Modifier.width(18.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = "${channel.number.takeIf { it > 0 } ?: ""} ${channel.name}".trim(),
                    style = MaterialTheme.typography.headlineSmall,
                    color = tokens.colors.textPrimary,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "${channel.groupName} · ${channel.playlistName}",
                    style = MaterialTheme.typography.labelSmall,
                    color = tokens.colors.textMuted,
                )
                Spacer(Modifier.height(8.dp))
                if (shown != null) {
                    Text(
                        text = shown.title,
                        style = MaterialTheme.typography.titleMedium,
                        color = tokens.colors.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "${IptvTime.clock(shown.startMs)} – ${IptvTime.clock(shown.stopMs)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = tokens.colors.textSecondary,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = programmeTimingLabel(shown, nowMs),
                        style = MaterialTheme.typography.labelSmall,
                        color = if (shown.isLive(nowMs)) tokens.colors.accent else tokens.colors.textMuted,
                    )
                    if (shown.isLive(nowMs)) {
                        Spacer(Modifier.height(6.dp))
                        LinearProgressIndicator(
                            progress = { shown.progress(nowMs) },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    if (!shown.description.isNullOrBlank()) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = shown.description,
                            style = MaterialTheme.typography.bodySmall,
                            color = tokens.colors.textMuted,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                } else {
                    Text(
                        text = "No guide data for this channel yet.",
                        style = MaterialTheme.typography.bodySmall,
                        color = tokens.colors.textMuted,
                    )
                }
                if (focusedProgramme == null && next != null) {
                    Text(
                        text = "Next ${IptvTime.clock(next.startMs)} · ${next.title}",
                        style = MaterialTheme.typography.labelSmall,
                        color = tokens.colors.textMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Spacer(Modifier.width(18.dp))
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Button(
                    onClick = {
                        IptvRepository.markRecent(channel)
                        launch?.let(onPlay)
                    },
                    enabled = launch != null,
                ) {
                    Icon(Icons.Filled.PlayArrow, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text(
                        if (shown != null && !shown.isLive(nowMs)) "Watch live" else "Watch",
                    )
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    text = IptvTime.clock(nowMs),
                    style = MaterialTheme.typography.labelMedium,
                    color = tokens.colors.accent,
                )
            }
        }
    }
}

@Composable
private fun GuideChannelRow(
    state: IptvUiState,
    channel: IptvChannel,
    channelNumber: Int,
    nowMs: Long,
    windowStart: Long,
    minuteWidth: Dp,
    nameWidth: Dp,
    gridWidth: Dp,
    selected: Boolean,
    focusedProgramme: IptvProgramme?,
    onSelect: () -> Unit,
    onFocusProgramme: (IptvProgramme) -> Unit,
) {
    val tokens = MaterialTheme.nuvio
    val programmes = state.programmesFor(channel)
    val windowEnd = windowStart + GUIDE_WINDOW_MINUTES * 60_000L
    val nowOffset = ((nowMs - windowStart) / 60_000f) * minuteWidth.value
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(56.dp)
            .clickable(onClick = onSelect)
            .background(
                if (selected) tokens.colors.overlaySelected else Color.Transparent,
                RoundedCornerShape(10.dp),
            ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            modifier = Modifier.width(nameWidth).fillMaxHeight().padding(start = 6.dp, end = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = channelNumber.toString().padStart(5, '0'),
                style = MaterialTheme.typography.labelSmall,
                color = tokens.colors.textMuted,
                modifier = Modifier.width(44.dp),
            )
            GuideChannelLogo(channel, 30.dp)
            Spacer(Modifier.width(8.dp))
            Text(
                text = channel.name,
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.bodySmall,
                color = tokens.colors.textPrimary,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Box(
            modifier = Modifier.width(gridWidth).fillMaxHeight(),
        ) {
            repeat(6) { index ->
                Box(
                    Modifier
                        .offset(x = minuteWidth * 30f * index)
                        .width(1.dp)
                        .fillMaxHeight()
                        .background(tokens.colors.borderSubtle.copy(alpha = 0.45f)),
                )
            }
            Row(Modifier.fillMaxSize()) {
                var cursor = windowStart
                programmes.forEach { programme ->
                    if (programme.stopMs <= windowStart || programme.startMs >= windowEnd) {
                        return@forEach
                    }
                    val start = maxOf(programme.startMs, windowStart)
                    val stop = minOf(programme.stopMs, windowEnd)
                    val gap = ((start - cursor) / 60_000f).coerceAtLeast(0f)
                    if (gap > 0f) Spacer(Modifier.width(minuteWidth * gap))
                    val width = minuteWidth * ((stop - start) / 60_000f).coerceAtLeast(1f)
                    GuideProgrammeCell(
                        programme = programme,
                        live = programme.isLive(nowMs),
                        selected = focusedProgramme?.let { focused ->
                            focused.startMs == programme.startMs && focused.title == programme.title
                        } == true,
                        width = width,
                        onClick = { onFocusProgramme(programme) },
                        modifier = Modifier.padding(vertical = 4.dp, horizontal = 1.dp),
                    )
                    cursor = stop
                }
            }
            if (nowMs in windowStart until windowEnd) {
                Box(
                    Modifier
                        .offset(x = minuteWidth * (nowOffset / minuteWidth.value))
                        .width(2.dp)
                        .fillMaxHeight()
                        .background(tokens.colors.accent),
                )
            }
        }
    }
}

private fun programmeTimingLabel(programme: IptvProgramme, nowMs: Long): String {
    if (programme.isLive(nowMs)) {
        val minutes = ((programme.stopMs - nowMs) / 60_000L).coerceAtLeast(0)
        return if (minutes < 1) "Live · less than a minute left" else "Live · $minutes min left"
    }
    if (nowMs < programme.startMs) {
        val totalMinutes = ((programme.startMs - nowMs) / 60_000L).coerceAtLeast(1)
        val hours = totalMinutes / 60
        val minutes = totalMinutes % 60
        val wait = when {
            hours > 0 && minutes > 0 -> "${hours}h ${minutes} min"
            hours > 0 -> "${hours}h"
            else -> "$minutes min"
        }
        return "Starts in $wait"
    }
    return "Ended"
}

@Composable
private fun GuideProgrammeCell(
    programme: IptvProgramme,
    live: Boolean,
    selected: Boolean,
    width: Dp,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val tokens = MaterialTheme.nuvio
    Surface(
        modifier = modifier
            .width(width)
            .fillMaxHeight()
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(8.dp),
        color = if (selected) tokens.colors.overlaySelected else tokens.colors.surfaceElevated,
        border = when {
            selected -> androidx.compose.foundation.BorderStroke(2.dp, tokens.colors.accent)
            live -> androidx.compose.foundation.BorderStroke(1.dp, tokens.colors.accent)
            else -> null
        },
    ) {
        Column(Modifier.fillMaxSize().padding(horizontal = 7.dp, vertical = 5.dp)) {
            Text(
                text = programme.title,
                style = MaterialTheme.typography.labelSmall,
                color = if (selected || live) tokens.colors.textPrimary else tokens.colors.textSecondary,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = if (live) "ON NOW · ${IptvTime.clock(programme.startMs)}" else IptvTime.clock(programme.startMs),
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                color = if (live) tokens.colors.accent else tokens.colors.textMuted,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun GuideChannelLogo(channel: IptvChannel, size: Dp) {
    val tokens = MaterialTheme.nuvio
    Box(
        modifier = Modifier
            .size(size)
            .clip(RoundedCornerShape(8.dp))
            .background(tokens.colors.surfaceElevated),
        contentAlignment = Alignment.Center,
    ) {
        if (!channel.logo.isNullOrBlank()) {
            NuvioAsyncImage(
                model = channel.logo,
                contentDescription = channel.name,
                modifier = Modifier.fillMaxSize().padding(3.dp),
                contentScale = ContentScale.Fit,
            )
        } else {
            Text(
                text = channel.name.take(1).uppercase(),
                style = MaterialTheme.typography.labelMedium,
                color = tokens.colors.textMuted,
            )
        }
    }
}
