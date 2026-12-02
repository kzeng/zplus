package com.kzeng.zplus.ui.page

import android.content.Context
import androidx.compose.foundation.clickable
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.ArrowDropDown
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Favorite
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Subscriptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.kzeng.zplus.R
import com.kzeng.zplus.ui.component.BrandMark
import com.kzeng.zplus.ui.component.ChannelLogo
import com.kzeng.zplus.ui.component.SearchBar
import com.kzeng.zplus.util.manager.ChannelLibraryManager
import com.kzeng.zplus.util.manager.ManagedChannel
import kotlinx.coroutines.launch
import java.util.Locale

private const val DEFAULT_PLAYLIST = "https://iptv-org.github.io/iptv/index.m3u"
private const val COUNTRY_CATEGORY_PREFIX = "country:"
private val supportedCountryCodes = setOf("CN", "US", "GB", "FR", "DE", "JP")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChannelLibraryPage(
    onNavigateToSettings: () -> Unit,
    onNavigateToHistory: () -> Unit,
    onPlay: (playlist: String, channelUrl: String, title: String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val state by ChannelLibraryManager.state.collectAsState()
    var search by remember { mutableStateOf("") }
    var isSearching by remember { mutableStateOf(false) }
    var selectedCategory by remember { mutableStateOf("") }
    var categoryMenuExpanded by remember { mutableStateOf(false) }
    var editingChannel by remember { mutableStateOf<ManagedChannel?>(null) }
    var aliasInput by remember { mutableStateOf("") }
    var customCategoryInput by remember { mutableStateOf("") }

    LaunchedEffect(Unit) {
        ChannelLibraryManager.load(context)
        val library = ChannelLibraryManager.state.value
        if (library.channels.isEmpty()) {
            val initialSource = library.source.ifBlank { DEFAULT_PLAYLIST }
            ChannelLibraryManager.sync(context, initialSource)
        }
    }

    val activeChannels = state.channels.filter { it.available }
    val categories = remember(activeChannels) {
        val groupCategories = activeChannels.flatMap { it.sourceGroups + it.customCategory.split(';') }
            .map(String::trim).filter(String::isNotEmpty)
        val countryCategories = activeChannels.flatMap { countryCategoryCodes(it.country) }
            .distinct().map { "$COUNTRY_CATEGORY_PREFIX$it" }
        (groupCategories + countryCategories).distinct().sorted()
    }
    val visibleChannels = remember(activeChannels, search, selectedCategory) {
        activeChannels.filter { channel ->
            val matchesCategory = when (selectedCategory) {
                "__favorites__" -> channel.favorite
                "" -> true
                else -> if (selectedCategory.startsWith(COUNTRY_CATEGORY_PREFIX)) {
                    selectedCategory.removePrefix(COUNTRY_CATEGORY_PREFIX) in countryCategoryCodes(channel.country)
                } else {
                    selectedCategory in channel.sourceGroups || selectedCategory in channel.customCategory.split(';').map(String::trim)
                }
            }
            val query = search.trim()
            matchesCategory && (query.isEmpty() || channel.displayName.contains(query, true) ||
                channel.sourceName.contains(query, true) || channel.tvgId.contains(query, true))
        }
    }
    val lazyState = rememberLazyListState()

    LaunchedEffect(search, selectedCategory) {
        if (visibleChannels.isNotEmpty()) lazyState.scrollToItem(0)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        BrandMark()
                        Spacer(Modifier.size(8.dp))
                        Text(stringResource(R.string.channel_library))
                    }
                },
                actions = {
                    IconButton(onClick = onNavigateToHistory) {
                        Icon(Icons.Outlined.Subscriptions, contentDescription = stringResource(R.string.history))
                    }
                    IconButton(onClick = onNavigateToSettings) {
                        Icon(Icons.Outlined.Settings, contentDescription = stringResource(R.string.settings))
                    }
                }
            )
        }
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp).height(40.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.channel_count, visibleChannels.size),
                    style = MaterialTheme.typography.titleMedium
                )
                IconButton(
                    onClick = {
                        isSearching = !isSearching
                        if (!isSearching) search = ""
                    },
                    modifier = Modifier.size(40.dp)
                ) {
                    Icon(Icons.Outlined.Search, contentDescription = stringResource(R.string.search))
                }
            }
            AnimatedVisibility(visible = isSearching) {
                SearchBar(
                    modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
                    text = search,
                    placeholderText = stringResource(R.string.search_channels),
                    onValueChange = { search = it }
                )
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Box {
                    FilterChip(
                        selected = selectedCategory.isNotEmpty() && selectedCategory != "__favorites__",
                        onClick = { categoryMenuExpanded = true },
                        label = {
                            val categoryLabel = if (selectedCategory.isEmpty() || selectedCategory == "__favorites__") {
                                stringResource(R.string.all_channels)
                            } else {
                                localizedCategoryLabel(selectedCategory)
                            }
                            Text(stringResource(R.string.category_filter, categoryLabel), maxLines = 1)
                        },
                        trailingIcon = { Icon(Icons.Outlined.ArrowDropDown, contentDescription = null) }
                    )
                    DropdownMenu(
                        expanded = categoryMenuExpanded,
                        onDismissRequest = { categoryMenuExpanded = false }
                    ) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.all_channels)) },
                            leadingIcon = if (selectedCategory.isEmpty()) {
                                { Icon(Icons.Outlined.Check, contentDescription = null) }
                            } else null,
                            onClick = {
                                selectedCategory = ""
                                categoryMenuExpanded = false
                            }
                        )
                        categories.forEach { category ->
                            DropdownMenuItem(
                                text = { Text(localizedCategoryLabel(category)) },
                                leadingIcon = if (selectedCategory == category) {
                                    { Icon(Icons.Outlined.Check, contentDescription = null) }
                                } else null,
                                onClick = {
                                    selectedCategory = category
                                    categoryMenuExpanded = false
                                }
                            )
                        }
                    }
                }
                FilterChip(
                    selected = selectedCategory == "__favorites__",
                    onClick = { selectedCategory = if (selectedCategory == "__favorites__") "" else "__favorites__" },
                    label = { Text(stringResource(R.string.favorites)) }
                )
            }
            if (visibleChannels.isEmpty()) {
                Text(
                    text = if (activeChannels.isEmpty()) stringResource(R.string.channel_library_empty) else stringResource(R.string.no_channels_found),
                    modifier = Modifier.padding(top = 24.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                LazyColumn(state = lazyState, verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.weight(1f)) {
                    items(visibleChannels, key = { it.stableKey }) { channel ->
                        ChannelLibraryItem(
                            channel = channel,
                            showRemoveFavorite = selectedCategory == "__favorites__",
                            onPlay = { onPlay(state.source, channel.url, channel.displayName) },
                            onFavorite = {
                                scope.launch { ChannelLibraryManager.updateChannel(context, channel.copy(favorite = !channel.favorite)) }
                            },
                            onEdit = {
                                aliasInput = channel.alias
                                customCategoryInput = channel.customCategory
                                editingChannel = channel
                            }
                        )
                    }
                }
            }
        }
    }

    editingChannel?.let { channel ->
        AlertDialog(
            onDismissRequest = { editingChannel = null },
            title = { Text(stringResource(R.string.edit_channel)) },
            text = {
                Column {
                    OutlinedTextField(value = aliasInput, onValueChange = { aliasInput = it }, label = { Text(stringResource(R.string.channel_alias)) }, singleLine = true)
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(value = customCategoryInput, onValueChange = { customCategoryInput = it }, label = { Text(stringResource(R.string.custom_category)) }, supportingText = { Text(stringResource(R.string.custom_category_hint)) }, singleLine = true)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch {
                        ChannelLibraryManager.updateChannel(context, channel.copy(alias = aliasInput.trim(), customCategory = customCategoryInput.trim()))
                    }
                    editingChannel = null
                }) { Text(stringResource(R.string.save)) }
            },
            dismissButton = { TextButton(onClick = { editingChannel = null }) { Text(stringResource(R.string.cancel)) } }
        )
    }
}

@Composable
private fun ChannelLibraryItem(
    channel: ManagedChannel,
    showRemoveFavorite: Boolean,
    onPlay: () -> Unit,
    onFavorite: () -> Unit,
    onEdit: () -> Unit
) {
    Card(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().clickable(onClick = onPlay).padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            ChannelLogo(
                logoUrl = channel.logoUrl,
                contentDescription = channel.displayName,
                modifier = Modifier.size(42.dp),
                maxWidth = 42.dp,
                maxHeight = 42.dp
            )
            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                Text(channel.displayName, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (channel.alias.isNotBlank()) Text(channel.sourceName, style = MaterialTheme.typography.bodySmall, maxLines = 1, color = MaterialTheme.colorScheme.onSurfaceVariant)
                val labels = (channel.sourceGroups + channel.customCategory.split(';').map(String::trim)).filter(String::isNotBlank).distinct().joinToString(" · ")
                if (labels.isNotBlank()) Text(labels, style = MaterialTheme.typography.bodySmall, maxLines = 1, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (showRemoveFavorite) {
                IconButton(onClick = onFavorite) {
                    Icon(Icons.Outlined.Delete, contentDescription = stringResource(R.string.remove_favorite), tint = MaterialTheme.colorScheme.error)
                }
            } else {
                IconButton(onClick = onFavorite) {
                    Icon(if (channel.favorite) Icons.Outlined.Favorite else Icons.Outlined.FavoriteBorder, contentDescription = stringResource(if (channel.favorite) R.string.remove_favorite else R.string.add_favorite), tint = if (channel.favorite) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            IconButton(onClick = onEdit) { Icon(Icons.Outlined.Edit, contentDescription = stringResource(R.string.edit_channel)) }
            IconButton(onClick = onPlay) { Icon(Icons.Default.PlayArrow, contentDescription = stringResource(R.string.play)) }
        }
    }
}

@Composable
private fun localizedCategoryLabel(category: String): String = when (category.lowercase(Locale.ROOT)) {
    "country:cn" -> stringResource(R.string.country_china)
    "country:us" -> stringResource(R.string.country_united_states)
    "country:gb" -> stringResource(R.string.country_united_kingdom)
    "country:fr" -> stringResource(R.string.country_france)
    "country:de" -> stringResource(R.string.country_germany)
    "country:jp" -> stringResource(R.string.country_japan)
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

private fun countryCategoryCodes(country: String): Set<String> = country
    .split(Regex("[,;|]"))
    .mapNotNull { raw ->
        when (raw.trim().uppercase(Locale.ROOT)) {
            "CN", "CHN", "CHINA" -> "CN"
            "US", "USA", "UNITED STATES", "UNITED STATES OF AMERICA" -> "US"
            "GB", "GBR", "UK", "UNITED KINGDOM" -> "GB"
            "FR", "FRA", "FRANCE" -> "FR"
            "DE", "DEU", "GERMANY" -> "DE"
            "JP", "JPN", "JAPAN" -> "JP"
            else -> null
        }
    }
    .filter { it in supportedCountryCodes }
    .toSet()
