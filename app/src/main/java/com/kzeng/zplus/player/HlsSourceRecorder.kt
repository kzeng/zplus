package com.kzeng.zplus.player

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.media3.common.MediaItem
import androidx.media3.transformer.Composition
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.Transformer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.suspendCancellableCoroutine
import java.io.File
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Records clear HLS MPEG-TS segments. DRM, encrypted playlists, byte ranges and fMP4 are rejected. */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
object HlsSourceRecorder {
    suspend fun record(
        context: Context,
        sourceUrl: String,
        title: String,
        userAgent: String? = null,
        onSaved: suspend (uri: Uri, partial: Boolean) -> Unit = { _, _ -> }
    ): Uri = withContext(Dispatchers.IO) {
        val cleanUrl = KodiUrlParser.cleanUrl(sourceUrl)
        val requestUserAgent = userAgent ?: KodiUrlParser.extractUserAgent(sourceUrl)
        require(cleanUrl.startsWith("http://", true) || cleanUrl.startsWith("https://", true)) {
            "Only HTTP HLS sources can be recorded"
        }
        val tempDir = File(context.cacheDir, "recordings").apply { mkdirs() }
        val id = UUID.randomUUID().toString()
        val transportStream = File(tempDir, "$id.ts")
        var downloaded = 0
        var failure: Exception? = null

        try {
            val mediaUrl = resolveMediaPlaylist(cleanUrl, requestUserAgent)
            val seen = mutableSetOf<Long>()
            var nextSequence: Long? = null
            transportStream.outputStream().buffered().use { output ->
                while (true) {
                    val playlist = fetchText(mediaUrl, requestUserAgent)
                    val parsed = parseMediaPlaylist(mediaUrl, playlist)
                    if (nextSequence == null) nextSequence = parsed.firstSequence
                    val segments = parsed.segments.filter { it.sequence >= (nextSequence ?: 0L) && it.sequence !in seen }
                    for (segment in segments) {
                        val size = fetchSegment(segment.url, requestUserAgent, output)
                        seen += segment.sequence
                        nextSequence = segment.sequence + 1
                        downloaded += size
                    }
                    output.flush()
                    if (parsed.endList) break
                    delay((parsed.targetDurationMs / 2).coerceIn(750L, 3000L))
                }
            }
        } catch (cancelled: CancellationException) {
            // User tapped Stop. Finalize the segments already received below.
        } catch (error: Exception) {
            failure = error
        }

        if (downloaded == 0) {
            transportStream.delete()
            throw failure ?: IllegalStateException("No HLS segments were recorded")
        }

        val saved = withContext(NonCancellable + Dispatchers.IO) {
            val mp4 = File(tempDir, "$id.mp4")
            val saved = runCatching {
                convertToMp4(context, transportStream, mp4)
                publish(context, mp4, title, "mp4", "video/mp4")
            }.getOrElse {
                publish(context, transportStream, title, "ts", "video/mp2t")
            }
            transportStream.delete()
            mp4.delete()
            saved
        }
        withContext(NonCancellable + Dispatchers.Main) { onSaved(saved, failure != null) }
        saved
    }

    private data class Segment(val sequence: Long, val url: String)
    private data class MediaPlaylist(val firstSequence: Long, val targetDurationMs: Long, val endList: Boolean, val segments: List<Segment>)

    private fun resolveMediaPlaylist(initialUrl: String, userAgent: String?): String {
        var url = initialUrl
        repeat(4) {
            val content = fetchText(url, userAgent)
            if (!content.trimStart().startsWith("#EXTM3U")) throw IllegalArgumentException("The selected source is not an HLS playlist")
            val lines = content.lineSequence().map(String::trim).toList()
            val variants = mutableListOf<Pair<Long, String>>()
            lines.forEachIndexed { index, line ->
                if (line.startsWith("#EXT-X-STREAM-INF:")) {
                    val bandwidth = Regex("(?:AVERAGE-)?BANDWIDTH=(\\d+)").find(line)?.groupValues?.get(1)?.toLongOrNull() ?: 0L
                    val variant = lines.drop(index + 1).firstOrNull { it.isNotBlank() && !it.startsWith('#') }
                    if (variant != null) variants += bandwidth to URI(url).resolve(variant).toString()
                }
            }
            if (variants.isEmpty()) return url
            url = variants.maxBy { it.first }.second
        }
        throw IllegalArgumentException("HLS playlist has too many nested variant playlists")
    }

    private fun parseMediaPlaylist(url: String, content: String): MediaPlaylist {
        require(content.trimStart().startsWith("#EXTM3U")) { "The source stopped returning an HLS playlist" }
        require(content.lineSequence().filter { it.startsWith("#EXT-X-KEY:") }
            .all { it.contains("METHOD=NONE", ignoreCase = true) }) {
            "Encrypted or DRM protected HLS streams cannot be recorded"
        }
        require(!content.contains("#EXT-X-SESSION-KEY:") && !content.contains("#EXT-X-MAP:") && !content.contains("#EXT-X-BYTERANGE:")) {
            "This HLS segment format is not supported; use a clear MPEG-TS playlist"
        }
        val lines = content.lineSequence().map(String::trim).toList()
        val firstSequence = lines.firstOrNull { it.startsWith("#EXT-X-MEDIA-SEQUENCE:") }
            ?.substringAfter(':')?.toLongOrNull() ?: 0L
        val targetDuration = lines.firstOrNull { it.startsWith("#EXT-X-TARGETDURATION:") }
            ?.substringAfter(':')?.toDoubleOrNull()?.times(1000)?.toLong() ?: 4000L
        var sequence = firstSequence
        val segments = mutableListOf<Segment>()
        lines.filter { it.isNotBlank() && !it.startsWith('#') }.forEach { line ->
            segments += Segment(sequence++, URI(url).resolve(line).toString())
        }
        return MediaPlaylist(firstSequence, targetDuration, lines.any { it == "#EXT-X-ENDLIST" }, segments)
    }

    private fun fetchText(url: String, userAgent: String?): String = fetchBytes(url, userAgent).toString(Charsets.UTF_8)

    private fun fetchBytes(url: String, userAgent: String?): ByteArray {
        val connection = createConnection(url, userAgent)
        return try {
            if (connection.responseCode !in 200..299) throw IllegalStateException("HTTP ${connection.responseCode} while reading HLS source")
            connection.inputStream.use { it.readBytes() }
        } finally {
            connection.disconnect()
        }
    }

    private fun fetchSegment(url: String, userAgent: String?, output: java.io.OutputStream): Int {
        val connection = createConnection(url, userAgent)
        return try {
            if (connection.responseCode !in 200..299) throw IllegalStateException("HTTP ${connection.responseCode} while reading an HLS segment")
            connection.inputStream.buffered().use { input ->
                val firstByte = input.read()
                require(firstByte == 0x47) { "This HLS segment format is not supported; use MPEG-TS segments" }
                output.write(firstByte)
                var total = 1
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    output.write(buffer, 0, count)
                    total += count
                }
                total
            }
        } finally {
            connection.disconnect()
        }
    }

    private fun createConnection(url: String, userAgent: String?): HttpURLConnection {
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.connectTimeout = 15_000
        connection.readTimeout = 30_000
        connection.instanceFollowRedirects = true
        connection.setRequestProperty("User-Agent", userAgent ?: "Zplus")
        return connection
    }

private suspend fun convertToMp4(context: Context, input: File, output: File) = withContext(Dispatchers.Main.immediate) {
    suspendCancellableCoroutine<Unit> { continuation ->
        val transformer = Transformer.Builder(context)
            .addListener(object : Transformer.Listener {
                override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                    if (continuation.isActive) continuation.resume(Unit)
                }

                override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) {
                    if (continuation.isActive) continuation.resumeWithException(exportException)
                }
            })
            .build()
        continuation.invokeOnCancellation { transformer.cancel() }
        transformer.start(MediaItem.fromUri(Uri.fromFile(input)), output.absolutePath)
    }
    }

    private fun publish(context: Context, file: File, title: String, extension: String, mimeType: String): Uri {
        val resolver = context.contentResolver
        val timestamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val safeTitle = title.replace(Regex("[^A-Za-z0-9._-]+"), "_").trim('_').take(80).ifBlank { "Live" }
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, "${safeTitle}_$timestamp.$extension")
            put(MediaStore.Video.Media.MIME_TYPE, mimeType)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.Video.Media.RELATIVE_PATH, "Movies/Zplus")
                put(MediaStore.Video.Media.IS_PENDING, 1)
            }
        }
        val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
            ?: throw IllegalStateException("Could not create a recording in Movies/Zplus")
        try {
            resolver.openOutputStream(uri)?.use { output -> file.inputStream().use { it.copyTo(output) } }
                ?: throw IllegalStateException("Could not write the recording")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                resolver.update(uri, ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }, null, null)
            }
            return uri
        } catch (error: Exception) {
            resolver.delete(uri, null, null)
            throw error
        }
    }
}
