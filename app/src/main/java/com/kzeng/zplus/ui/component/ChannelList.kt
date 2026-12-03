package com.kzeng.zplus.ui.component

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.ArrowDropDown
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.kzeng.zplus.R
import com.kzeng.zplus.ui.common.HapticFeedback.slightHapticFeedback
import com.kzeng.zplus.util.manager.ChannelLibraryManager
import com.kzeng.zplus.util.parser.M3U8Channel
import com.kzeng.zplus.util.manager.SettingsManager
import java.util.Locale
import kotlinx.coroutines.launch

private enum class PlayerChannelPage { PROGRAM_GUIDE, CHANNELS, FAVORITES }

@Composable
fun ChannelListSection(
    channels: List<M3U8Channel>,
    currentChannelUrl: String,
    epgPrograms: List<com.kzeng.zplus.util.parser.EpgProgram>,
    isLoadingEpg: Boolean,
    modifier: Modifier = Modifier,
    actualPlayingUrl: String? = null,
    isLoadingChannels: Boolean,
    listState: LazyListState,
    media3Player: com.kzeng.zplus.player.Media3Player?,
    onChannelClick: (M3U8Channel) -> Unit
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    val channelLibraryState by ChannelLibraryManager.state.collectAsState()
    val showPlayerStatsButton = remember { SettingsManager.getShowPlayerStats(context) }
    var searchQuery by remember { mutableStateOf("") }
    var isSearching by remember { mutableStateOf(false) }
    var selectedGroup by remember { mutableStateOf("") }
    var selectedPage by remember { mutableStateOf(PlayerChannelPage.CHANNELS) }
    var groupMenuExpanded by remember { mutableStateOf(false) }
    
    val groupSet = remember(channels) {
        channels.flatMap { it.group.split(";").map { tag -> tag.trim() } }
            .filter { it.isNotEmpty() }
            .toSet()
            .sorted()
    }
    
    val filteredChannels = remember(channels, channelLibraryState.channels, searchQuery, selectedGroup, selectedPage) {
        var result = channels
        if (selectedPage == PlayerChannelPage.FAVORITES) {
            result = result.filter { channel -> ChannelLibraryManager.isFavorite(channel) }
        } else if (selectedPage == PlayerChannelPage.CHANNELS && selectedGroup.isNotEmpty()) {
            result = result.filter { channel ->
                channel.group.split(";").any { it.trim() == selectedGroup }
            }
        }
        val normalizedQuery = searchQuery.trim()
        if (normalizedQuery.isNotEmpty()) {
            result = result.filter { channel ->
                channel.name.contains(normalizedQuery, ignoreCase = true)
            }
        }
        result
    }
    
    LaunchedEffect(isSearching) {
        if (!isSearching && currentChannelUrl.isNotEmpty()) {
            val currentIndex = channels.indexOfFirst { it.url == currentChannelUrl }
            if (currentIndex >= 0) {
                listState.animateScrollToItem(currentIndex)
            }
        }
    }

    LaunchedEffect(searchQuery, selectedGroup, selectedPage) {
        listState.scrollToItem(0)
    }
    
    Column(modifier = modifier) {
        var showStatsDialog by remember { mutableStateOf(false) }
        
        if (channels.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .padding(top = 8.dp)
                    .height(40.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (selectedPage == PlayerChannelPage.PROGRAM_GUIDE) {
                        stringResource(R.string.program_list)
                    } else {
                        stringResource(R.string.channel_count, filteredChannels.size)
                    },
                    style = MaterialTheme.typography.titleMedium
                )
                if (channels.size > 1 || showPlayerStatsButton) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (channels.size > 1 && selectedPage != PlayerChannelPage.PROGRAM_GUIDE) {
                            IconButton(
                                onClick = {
                                    view.slightHapticFeedback()
                                    isSearching = !isSearching
                                    if (!isSearching) searchQuery = ""
                                },
                                modifier = Modifier.size(40.dp)
                            ) {
                                Icon(Icons.Outlined.Search, stringResource(R.string.search))
                            }
                        }
                        if (showPlayerStatsButton) {
                            Spacer(modifier = Modifier.width(4.dp))
                            IconButton(
                                onClick = { showStatsDialog = true },
                                modifier = Modifier.size(40.dp)
                            ) {
                                Icon(Icons.Default.Info, "Stats")
                            }
                        }
                    }
                }
            }

            if (channels.size > 1 && selectedPage != PlayerChannelPage.PROGRAM_GUIDE) {
                AnimatedVisibility(visible = isSearching) {
                    SearchBar(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp)
                            .padding(top = 2.dp, bottom = 0.dp),
                        text = searchQuery,
                        placeholderText = stringResource(R.string.search_channels),
                        onValueChange = { searchQuery = it },
                        onClear = {
                            scope.launch {
                                val currentIndex = channels.indexOfFirst { it.url == currentChannelUrl }
                                if (currentIndex >= 0) {
                                    listState.animateScrollToItem(currentIndex)
                                }
                            }
                        }
                    )
                }
            }

            if (channels.isNotEmpty()) {
                Spacer(modifier = Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    FilterChip(
                        selected = selectedPage == PlayerChannelPage.PROGRAM_GUIDE,
                        onClick = {
                            view.slightHapticFeedback()
                            selectedPage = PlayerChannelPage.PROGRAM_GUIDE
                            isSearching = false
                        },
                        label = { Text(stringResource(R.string.program_list)) }
                    )
                    FilterChip(
                        selected = selectedPage == PlayerChannelPage.CHANNELS,
                        onClick = {
                            view.slightHapticFeedback()
                            selectedPage = PlayerChannelPage.CHANNELS
                        },
                        label = { Text(stringResource(R.string.player_channels)) }
                    )
                    FilterChip(
                        selected = selectedPage == PlayerChannelPage.FAVORITES,
                        onClick = {
                            view.slightHapticFeedback()
                            selectedPage = PlayerChannelPage.FAVORITES
                            selectedGroup = ""
                        },
                        label = { Text(stringResource(R.string.favorites)) }
                    )
                    if (groupSet.size > 1 && selectedPage == PlayerChannelPage.CHANNELS) {
                        Box {
                            FilterChip(
                                selected = selectedGroup.isNotEmpty(),
                                onClick = { groupMenuExpanded = true },
                                label = {
                                    Text(
                                        stringResource(
                                            R.string.category_filter,
                                            if (selectedGroup.isEmpty()) stringResource(R.string.all) else localizedCategoryLabel(selectedGroup)
                                        ),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                },
                                trailingIcon = { Icon(Icons.Outlined.ArrowDropDown, contentDescription = null) }
                            )
                            DropdownMenu(
                                expanded = groupMenuExpanded,
                                onDismissRequest = { groupMenuExpanded = false }
                            ) {
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.all)) },
                                    leadingIcon = if (selectedGroup.isEmpty()) ({ Icon(Icons.Outlined.Check, contentDescription = null) }) else null,
                                    onClick = {
                                        view.slightHapticFeedback()
                                        selectedGroup = ""
                                        groupMenuExpanded = false
                                    }
                                )
                                groupSet.forEach { group ->
                                    DropdownMenuItem(
                                        text = { Text(localizedCategoryLabel(group), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                        leadingIcon = if (selectedGroup == group) ({ Icon(Icons.Outlined.Check, contentDescription = null) }) else null,
                                        onClick = {
                                            view.slightHapticFeedback()
                                            selectedGroup = group
                                            groupMenuExpanded = false
                                            scope.launch { listState.scrollToItem(0) }
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
                Spacer(modifier = Modifier.height(6.dp))
            } else {
                Spacer(modifier = Modifier.height(12.dp))
            }

            when (selectedPage) {
                PlayerChannelPage.PROGRAM_GUIDE -> when {
                    isLoadingEpg -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            CircularProgressIndicator()
                            Spacer(Modifier.height(12.dp))
                            Text(stringResource(R.string.program_guide_loading))
                        }
                    }
                    epgPrograms.none { it.stopTime > System.currentTimeMillis() } -> Box(
                        Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center
                    ) {
                        Text(
                            stringResource(R.string.program_guide_no_data),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    else -> EpgProgramList(epgPrograms, selectedDate = null, modifier = Modifier.fillMaxSize())
                }
                PlayerChannelPage.CHANNELS, PlayerChannelPage.FAVORITES -> LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 0.dp, bottom = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (filteredChannels.isEmpty()) {
                        item {
                            Text(
                                text = stringResource(
                                    if (selectedPage == PlayerChannelPage.FAVORITES) R.string.no_favorite_channels else R.string.no_channels_found
                                ),
                                modifier = Modifier.fillMaxWidth().padding(vertical = 24.dp),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    } else {
                        items(items = filteredChannels, key = { channel -> channel.id }) { channel ->
                            ChannelItem(
                                channel = channel,
                                isPlaying = channel.url == currentChannelUrl,
                                actualPlayingUrl = if (channel.url == currentChannelUrl) actualPlayingUrl else null,
                                onClick = { onChannelClick(channel) }
                            )
                        }
                    }
                }
            }
        } else if (isLoadingChannels) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(32.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator()
                    Spacer(modifier = Modifier.height(16.dp))
                    Text(stringResource(R.string.loading_channels))
                }
            }
        } else {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(32.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = stringResource(R.string.single_stream),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        
        if (showStatsDialog) {
            PlayerStatsDialog(
                media3Player = media3Player,
                onDismiss = { showStatsDialog = false }
            )
        }
    }
}

@Composable
private fun localizedCategoryLabel(category: String): String = when (category.trim().lowercase(Locale.ROOT)) {
    "animation" -> stringResource(R.string.category_animation)
    "auto" -> stringResource(R.string.category_auto)
    "business" -> stringResource(R.string.category_business)
    "classic" -> stringResource(R.string.category_classic)
    "comedy" -> stringResource(R.string.category_comedy)
    "cooking" -> stringResource(R.string.category_cooking)
    "culture" -> stringResource(R.string.category_culture)
    "documentary" -> stringResource(R.string.category_documentary)
    "education" -> stringResource(R.string.category_education)
    "entertainment" -> stringResource(R.string.category_entertainment)
    "family" -> stringResource(R.string.category_family)
    "general" -> stringResource(R.string.category_general)
    "interactive" -> stringResource(R.string.category_interactive)
    "kids" -> stringResource(R.string.category_kids)
    "legislative" -> stringResource(R.string.category_legislative)
    "lifestyle" -> stringResource(R.string.category_lifestyle)
    "movies" -> stringResource(R.string.category_movies)
    "music" -> stringResource(R.string.category_music)
    "news" -> stringResource(R.string.category_news)
    "outdoor" -> stringResource(R.string.category_outdoor)
    "public" -> stringResource(R.string.category_public)
    "relax" -> stringResource(R.string.category_relax)
    "religious" -> stringResource(R.string.category_religious)
    "science" -> stringResource(R.string.category_science)
    "series" -> stringResource(R.string.category_series)
    "shop" -> stringResource(R.string.category_shop)
    "sports" -> stringResource(R.string.category_sports)
    "travel" -> stringResource(R.string.category_travel)
    "undefined" -> stringResource(R.string.category_undefined)
    "weather" -> stringResource(R.string.category_weather)
    else -> category
}

@Composable
fun ChannelItem(
    channel: M3U8Channel,
    isPlaying: Boolean,
    actualPlayingUrl: String? = null,
    onClick: () -> Unit
) {
    val displayUrl = actualPlayingUrl ?: channel.url
    val tags = buildList {
        if (channel.group.isNotEmpty()) {
            channel.group.split(";").forEach { tag ->
                val trimmedTag = tag.trim()
                if (trimmedTag.isNotEmpty()) add(trimmedTag)
            }
        }
        if (channel.country.isNotEmpty()) add(channel.country)
        if (channel.language.isNotEmpty()) add(channel.language)
    }
    
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        colors = CardDefaults.cardColors(
            containerColor = if (isPlaying) 
                MaterialTheme.colorScheme.primaryContainer
            else 
                MaterialTheme.colorScheme.surfaceVariant
        )
    ) {
        var isEpgExpanded by remember { mutableStateOf(false) }
        
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 96.dp)
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        ChannelLogo(
                            logoUrl = channel.logoUrl,
                            contentDescription = channel.name
                        )
                        Text(
                            text = channel.name,
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    
                    Text(
                        text = displayUrl,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    
                    if (tags.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(4.dp))
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            tags.forEach { tag ->
                                Surface(
                                    shape = RoundedCornerShape(4.dp),
                                    color = MaterialTheme.colorScheme.surfaceVariant,
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))
                                ) {
                                    Text(
                                        text = tag,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                    )
                                }
                            }
                        }
                    }
                }
                
                if (isPlaying) {
                    Icon(
                        imageVector = Icons.Default.PlayArrow,
                        contentDescription = stringResource(R.string.playing),
                        tint = MaterialTheme.colorScheme.outline
                    )
                }
            }
            
            if (channel.epgPrograms.isNotEmpty()) {
                val currentTime = System.currentTimeMillis()
                val upcomingPrograms = remember(channel.epgPrograms) {
                    channel.epgPrograms.filter { it.stopTime > currentTime }
                }
                
                if (upcomingPrograms.isNotEmpty()) {
                    val currentProgram = upcomingPrograms.first()
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { isEpgExpanded = !isEpgExpanded }
                            .padding(horizontal = 16.dp)
                            .padding(top = 0.dp, bottom = 12.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = currentProgram.title,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.primary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            Icon(
                                imageVector = if (isEpgExpanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                                contentDescription = if (isEpgExpanded) "Collapse EPG" else "Expand EPG",
                                modifier = Modifier.size(16.dp),
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                        
                        AnimatedVisibility(visible = isEpgExpanded) {
                            EpgProgramList(
                                programs = upcomingPrograms.take(10),
                                selectedDate = null,
                                scrollable = false,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 8.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}
