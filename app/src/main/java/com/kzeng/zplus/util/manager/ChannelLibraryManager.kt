package com.kzeng.zplus.util.manager

import android.content.Context
import android.net.Uri
import com.kzeng.zplus.data.repository.PlayerRepository
import com.kzeng.zplus.util.common.Result
import com.kzeng.zplus.util.parser.M3U8Channel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class ManagedChannel(
    val stableKey: String,
    val sourceName: String,
    val url: String,
    val sourceGroups: List<String>,
    val country: String = "",
    val logoUrl: String,
    val tvgId: String,
    val licenseType: String?,
    val licenseKey: String?,
    val alias: String = "",
    val customCategory: String = "",
    val favorite: Boolean = false,
    val available: Boolean = true
) {
    val displayName: String get() = alias.ifBlank { sourceName }
}

data class ChannelLibraryState(
    val source: String = "",
    val channels: List<ManagedChannel> = emptyList(),
    val lastSync: Long = 0L,
    val loading: Boolean = false,
    val error: String? = null
)

/** Persists subscription metadata and user edits separately from the upstream M3U. */
object ChannelLibraryManager {
    private val _state = MutableStateFlow(ChannelLibraryState())
    val state: StateFlow<ChannelLibraryState> = _state.asStateFlow()

    private const val FILE_NAME = "channel-library.json"
    private const val BBC_EARTH_LOGO = "https://upload.wikimedia.org/wikipedia/commons/7/7e/BBC_Earth_2023.svg"
    private var initialized = false

    suspend fun load(context: Context) = withContext(Dispatchers.IO) {
        if (initialized) return@withContext
        val file = storageFile(context)
        if (file.exists()) {
            runCatching {
                val root = JSONObject(file.readText())
                val channelsJson = root.optJSONArray("channels") ?: JSONArray()
                _state.value = ChannelLibraryState(
                    source = root.optString("source"),
                    lastSync = root.optLong("lastSync"),
                    channels = (0 until channelsJson.length()).mapNotNull { index ->
                        channelsJson.optJSONObject(index)?.toManagedChannel()
                    }
                )
            }.onFailure {
                _state.value = ChannelLibraryState(error = it.message ?: "Unable to read saved channels")
            }
        }
        initialized = true
    }

    suspend fun sync(context: Context, source: String) = withContext(Dispatchers.IO) {
        val normalizedSource = source.trim()
        if (normalizedSource.isEmpty()) {
            _state.value = _state.value.copy(error = "Enter a playlist URL or import an M3U file")
            return@withContext
        }
        _state.value = _state.value.copy(source = normalizedSource, loading = true, error = null)
        persist(context)
        val repository = PlayerRepository(context.applicationContext)
        val result = if (normalizedSource.startsWith("http://") || normalizedSource.startsWith("https://")) {
            repository.parseM3U8FromUrl(normalizedSource)
        } else {
            runCatching {
                val uri = Uri.parse(normalizedSource)
                val content = context.contentResolver.openInputStream(uri)?.use { stream ->
                    stream.bufferedReader().use { it.readText() }
                } ?: error("Cannot open selected playlist")
                repository.parseM3U8FromContent(content)
            }.getOrElse {
                Result.Error(it as? Exception ?: Exception(it), it.message ?: "Unable to read playlist")
            }
        }
        when (result) {
            is Result.Success -> {
                val previousByKey = _state.value.channels.associateBy { it.stableKey }
                val keyOccurrences = mutableMapOf<String, Int>()
                val refreshed = result.data.map { channel ->
                    val baseKey = stableKey(channel)
                    val occurrence = keyOccurrences.getOrDefault(baseKey, 0)
                    keyOccurrences[baseKey] = occurrence + 1
                    val key = if (occurrence == 0) baseKey else "$baseKey#$occurrence"
                    val previous = previousByKey[key]
                    ManagedChannel(
                        stableKey = key,
                        sourceName = channel.name,
                        url = channel.url,
                        sourceGroups = channel.group.split(';').map(String::trim).filter(String::isNotEmpty).distinct(),
                        country = channel.country,
                        logoUrl = if (channel.name.contains("BBC Earth", ignoreCase = true) ||
                            channel.relationId.contains("BBCEarth", ignoreCase = true)
                        ) BBC_EARTH_LOGO else channel.logoUrl,
                        tvgId = channel.relationId,
                        licenseType = channel.licenseType,
                        licenseKey = channel.licenseKey,
                        alias = previous?.alias.orEmpty(),
                        customCategory = previous?.customCategory.orEmpty(),
                        favorite = previous?.favorite ?: false,
                        available = true
                    )
                }
                val currentKeys = refreshed.mapTo(mutableSetOf()) { it.stableKey }
                val missing = _state.value.channels.filter { it.stableKey !in currentKeys }
                    .map { it.copy(available = false) }
                _state.value = ChannelLibraryState(
                    source = normalizedSource,
                    channels = refreshed + missing,
                    lastSync = System.currentTimeMillis()
                )
                persist(context)
            }
            is Result.Error -> {
                _state.value = _state.value.copy(
                    loading = false,
                    error = result.message ?: result.exception.message ?: "Playlist sync failed"
                )
            }
        }
    }

    suspend fun updateChannel(context: Context, channel: ManagedChannel) = withContext(Dispatchers.IO) {
        _state.value = _state.value.copy(channels = _state.value.channels.map {
            if (it.stableKey == channel.stableKey) channel else it
        })
        persist(context)
    }

    fun isFavorite(channel: M3U8Channel?): Boolean {
        if (channel == null) return false
        val channels = _state.value.channels
        val exactMatch = channels.firstOrNull { it.url == channel.url }
        if (exactMatch != null) return exactMatch.favorite
        val key = stableKey(channel)
        return channels.firstOrNull { it.stableKey == key }?.favorite ?: false
    }

    suspend fun toggleFavorite(context: Context, channel: M3U8Channel) {
        load(context)
        withContext(Dispatchers.IO) {
            val channels = _state.value.channels
            val existingIndex = channels.indexOfFirst { it.url == channel.url }
                .takeIf { it >= 0 }
                ?: channels.indexOfFirst { it.stableKey == stableKey(channel) }

            if (existingIndex >= 0) {
                _state.value = _state.value.copy(
                    channels = channels.mapIndexed { index, managed ->
                        if (index == existingIndex) managed.copy(favorite = !managed.favorite) else managed
                    }
                )
            } else {
                _state.value = _state.value.copy(
                    channels = channels + ManagedChannel(
                        stableKey = stableKey(channel),
                        sourceName = channel.name,
                        url = channel.url,
                        sourceGroups = channel.group.split(';').map(String::trim).filter(String::isNotEmpty).distinct(),
                        country = channel.country,
                        logoUrl = channel.logoUrl,
                        tvgId = channel.relationId,
                        licenseType = channel.licenseType,
                        licenseKey = channel.licenseKey,
                        favorite = true
                    )
                )
            }
            persist(context)
        }
    }

    private suspend fun persist(context: Context) = withContext(Dispatchers.IO) {
        val state = _state.value
        val root = JSONObject().put("source", state.source).put("lastSync", state.lastSync)
        val channels = JSONArray()
        state.channels.forEach { channel -> channels.put(channel.toJson()) }
        root.put("channels", channels)
        val destination = storageFile(context)
        val temporary = File(destination.parentFile, "$FILE_NAME.tmp")
        temporary.writeText(root.toString())
        if (!temporary.renameTo(destination)) {
            destination.writeText(temporary.readText())
            temporary.delete()
        }
    }

    private fun storageFile(context: Context) = File(context.filesDir, FILE_NAME)

    private fun stableKey(channel: M3U8Channel): String {
        val tvgId = channel.relationId.trim()
        return stableKey(tvgId, channel.url)
    }

    private fun stableKey(tvgId: String, url: String): String =
        if (tvgId.isNotBlank()) "tvg:${tvgId.trim().lowercase()}" else "url:${url.substringBefore('|').trim()}"

    private fun ManagedChannel.toJson() = JSONObject().apply {
        put("stableKey", stableKey)
        put("sourceName", sourceName)
        put("url", url)
        put("sourceGroups", JSONArray(sourceGroups))
        put("country", country)
        put("logoUrl", logoUrl)
        put("tvgId", tvgId)
        put("licenseType", licenseType)
        put("licenseKey", licenseKey)
        put("alias", alias)
        put("customCategory", customCategory)
        put("favorite", favorite)
        put("available", available)
    }

    private fun JSONObject.toManagedChannel() = ManagedChannel(
        stableKey = optString("stableKey"),
        sourceName = optString("sourceName"),
        url = optString("url"),
        sourceGroups = (0 until (optJSONArray("sourceGroups")?.length() ?: 0)).mapNotNull {
            optJSONArray("sourceGroups")?.optString(it)?.takeIf(String::isNotBlank)
        },
        country = optString("country"),
        logoUrl = optString("logoUrl"),
        tvgId = optString("tvgId"),
        licenseType = optString("licenseType").takeIf(String::isNotBlank),
        licenseKey = optString("licenseKey").takeIf(String::isNotBlank),
        alias = optString("alias"),
        customCategory = optString("customCategory"),
        favorite = optBoolean("favorite"),
        available = optBoolean("available", true)
    )
}
