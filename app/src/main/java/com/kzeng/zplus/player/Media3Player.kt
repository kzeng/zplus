package com.kzeng.zplus.player

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.view.Surface
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import com.kzeng.zplus.util.NetworkUtils
import androidx.media3.common.Tracks
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class Media3Player(private val context: Context) {
    companion object {
        const val MAX_NETWORK_RETRIES = 3
        private val RETRY_DELAYS_MS = longArrayOf(2_000L, 4_000L, 8_000L)
    }

    var exoPlayer: ExoPlayer? = null
        private set
    internal var surface: Surface? = null
    private var currentHardwareAcceleration: Boolean = true
    private var initialM3uUrl: String? = null
    private var actualPlayingUrl: String? = null
    private var currentLicenseType: String? = null
    private var currentLicenseKey: String? = null
    private var currentUserAgent: String? = null
    private var appliedBufferMode = -1
    private var appliedQualityPreference = -1
    private val state = PlayerState(context = context)
    private val retryHandler = Handler(Looper.getMainLooper())
    private var networkRetryCount = 0
    private var pendingRetry: Runnable? = null

    var onPreparedListener: (() -> Unit)? = null
    var onBufferingListener: ((Boolean) -> Unit)? = null
    var onPlaybackStateChanged: ((isPlaying: Boolean, position: Long, bufferedPosition: Long, duration: Long) -> Unit)? = null
    var onErrorListener: ((error: String, isRetriable: Boolean) -> Unit)? = null
    var onTracksChangedListener: ((Tracks) -> Unit)? = null
    var onReconnectStateChangedListener: ((isReconnecting: Boolean, attempt: Int, canRetryManually: Boolean) -> Unit)? = null

    init {
        NetworkUtils.setupAndroid7SSL()
        state.context = context
        createPlayer(true)
    }
    
    private fun createPlayer(hardwareAcceleration: Boolean) {
        appliedBufferMode = com.kzeng.zplus.util.manager.SettingsManager.getPlaybackBufferMode(context)
        appliedQualityPreference = com.kzeng.zplus.util.manager.SettingsManager.getQualityPreference(context)
        val callbacks = PlayerCallbacks(
            onPrepared = { onPreparedListener?.invoke() },
            onBuffering = {
                if (!it && exoPlayer?.playbackState == androidx.media3.common.Player.STATE_READY && networkRetryCount > 0) {
                    pendingRetry?.let(retryHandler::removeCallbacks)
                    pendingRetry = null
                    networkRetryCount = 0
                    onReconnectStateChangedListener?.invoke(false, 0, false)
                }
                onBufferingListener?.invoke(it)
            },
            onStateChanged = { playing, pos, buffered, dur -> onPlaybackStateChanged?.invoke(playing, pos, buffered, dur) },
            onError = { msg, retriable -> onErrorListener?.invoke(msg, retriable) },
            onRetryWithFix = { retryWithFixedM3u8() },
            onReloadOriginal = { reloadOriginalUrl() },
            onRetryWithSoftwareDecoder = { retryWithSoftwareDecoder() },
            onRetryNetwork = { scheduleNetworkRetry(it) }
        )
        
        exoPlayer = PlayerFactory.createExoPlayer(
            context = context,
            hardwareAcceleration = hardwareAcceleration,
            urlUpgradeListener = PlayerListeners.createUrlUpgradeListener(
                isInitialLoad = { state.isInitialLoad },
                initialM3uUrl = { initialM3uUrl },
                onUrlResolved = { actualPlayingUrl = it }
            ),
            latencyMonitor = PlayerFactory.createLatencyMonitor { exoPlayer },
            combinedListener = PlayerListeners.createCombinedListener({ exoPlayer }, state, callbacks),
            licenseType = currentLicenseType,
            licenseKey = currentLicenseKey,
            userAgent = currentUserAgent,
            bufferMode = appliedBufferMode,
            qualityPreference = appliedQualityPreference
        )

        exoPlayer?.addListener(object : androidx.media3.common.Player.Listener {
            override fun onTracksChanged(tracks: Tracks) {
                onTracksChangedListener?.invoke(tracks)
            }
            override fun onTrackSelectionParametersChanged(parameters: androidx.media3.common.TrackSelectionParameters) {
                exoPlayer?.currentTracks?.let { onTracksChangedListener?.invoke(it) }
            }
        })
    }
    
    fun attachSurface(surface: Surface?) {
        if (this.surface === surface) {
            return
        }
        this.surface = surface
        try {
            if (surface == null || surface.isValid) {
                exoPlayer?.setVideoSurface(surface)
            }
        } catch (_: Exception) {
        }
    }
    
    fun setDataSource(url: String, licenseType: String? = null, licenseKey: String? = null) {
        cancelNetworkRetry(resetState = true)
        val cleanedUrl = KodiUrlParser.cleanUrl(url)
        val userAgent = KodiUrlParser.extractUserAgent(url)

        val needsRecreate = (licenseType != currentLicenseType) ||
                (licenseKey != currentLicenseKey) ||
                (userAgent != currentUserAgent)
        
        initialM3uUrl = cleanedUrl
        currentLicenseType = licenseType
        currentLicenseKey = licenseKey
        currentUserAgent = userAgent
        
        state.currentMediaUrl = cleanedUrl
        state.isInitialLoad = true
        state.isWaitingForNetworkRetry = false
        state.hasTriedM3u8Fix = false
        state.isFixingM3u8 = false
        state.hasTriedSoftwareDecoder = false
        actualPlayingUrl = null
        
        val currentSurface = surface
        val isRtmp = cleanedUrl.startsWith("rtmp", ignoreCase = true)
        
        if (needsRecreate && exoPlayer != null) {
            val currentPos = exoPlayer?.currentPosition ?: 0L
            val wasPlaying = exoPlayer?.isPlaying ?: false
            
            release()
            createPlayer(currentHardwareAcceleration)
            
            if (currentPos > 0) {
                exoPlayer?.seekTo(currentPos)
            }
            if (wasPlaying) {
                state.shouldPlayWhenReady = true
            }
        }
        
        exoPlayer?.apply {
            stop()
            clearMediaItems()
            clearVideoSurface()
            
            if (isRtmp) {
                val rtmpSource = androidx.media3.exoplayer.source.ProgressiveMediaSource.Factory(
                    androidx.media3.datasource.rtmp.RtmpDataSource.Factory()
                ).createMediaSource(MediaItem.fromUri(cleanedUrl))
                setMediaSource(rtmpSource)
            } else {
                setMediaItem(createMediaItem(cleanedUrl))
            }
            
            prepare()
            
            if (currentSurface != null && currentSurface.isValid) {
                setVideoSurface(currentSurface)
            }
        }
    }
    
    fun updateMediaTitle(title: String) {
        PlaybackService.currentTitle = title
    }
    
    private fun createMediaItem(url: String): MediaItem {
        val targetOffset = when (com.kzeng.zplus.util.manager.SettingsManager.getPlaybackBufferMode(context)) {
            0 -> 30_000L
            2 -> 5_000L
            else -> C.TIME_UNSET
        }
        val builder = MediaItem.Builder().setUri(url)
        if (targetOffset != C.TIME_UNSET) {
            builder.setLiveConfiguration(
                MediaItem.LiveConfiguration.Builder().setTargetOffsetMs(targetOffset).build()
            )
        }
        return builder.build()
    }

    private fun scheduleNetworkRetry(message: String) {
        if (networkRetryCount >= MAX_NETWORK_RETRIES) {
            state.isWaitingForNetworkRetry = false
            onBufferingListener?.invoke(false)
            onReconnectStateChangedListener?.invoke(false, networkRetryCount, true)
            onErrorListener?.invoke(message, true)
            return
        }

        val attempt = networkRetryCount + 1
        val delay = RETRY_DELAYS_MS[networkRetryCount.coerceAtMost(RETRY_DELAYS_MS.lastIndex)]
        networkRetryCount = attempt
        onBufferingListener?.invoke(true)
        onReconnectStateChangedListener?.invoke(true, attempt, false)
        pendingRetry?.let(retryHandler::removeCallbacks)
        val retry = Runnable {
            pendingRetry = null
            val player = exoPlayer ?: return@Runnable
            state.isWaitingForNetworkRetry = false
            state.shouldPlayWhenReady = true
            player.playWhenReady = true
            player.prepare()
        }
        pendingRetry = retry
        retryHandler.postDelayed(retry, delay)
    }

    private fun cancelNetworkRetry(resetState: Boolean) {
        pendingRetry?.let(retryHandler::removeCallbacks)
        pendingRetry = null
        if (resetState) {
            state.isWaitingForNetworkRetry = false
            networkRetryCount = 0
            onReconnectStateChangedListener?.invoke(false, 0, false)
        }
    }

    fun retryNow() {
        cancelNetworkRetry(resetState = true)
        val url = initialM3uUrl ?: return
        val licenseType = currentLicenseType
        val licenseKey = currentLicenseKey
        state.shouldPlayWhenReady = true
        state.isWaitingForNetworkRetry = false
        setDataSource(url, licenseType, licenseKey)
        start()
        onReconnectStateChangedListener?.invoke(true, 0, false)
    }

    fun setQualityPreference(preference: Int) {
        val player = exoPlayer ?: return
        val params = player.trackSelectionParameters.buildUpon()
            .clearOverridesOfType(androidx.media3.common.C.TRACK_TYPE_VIDEO)
            .setMaxVideoBitrate(if (preference == 1) 2_500_000 else Int.MAX_VALUE)
            .build()
        player.trackSelectionParameters = params
        appliedQualityPreference = preference
    }

    fun refreshPlaybackSettings() {
        val bufferMode = com.kzeng.zplus.util.manager.SettingsManager.getPlaybackBufferMode(context)
        val qualityPreference = com.kzeng.zplus.util.manager.SettingsManager.getQualityPreference(context)
        if (bufferMode == appliedBufferMode) {
            if (qualityPreference != appliedQualityPreference) setQualityPreference(qualityPreference)
            return
        }

        val url = initialM3uUrl ?: return
        val position = currentPosition
        val wasPlaying = exoPlayer?.playWhenReady == true
        val surfaceToRestore = surface
        val licenseType = currentLicenseType
        val licenseKey = currentLicenseKey
        release()
        createPlayer(currentHardwareAcceleration)
        setDataSource(url, licenseType, licenseKey)
        surfaceToRestore?.takeIf { it.isValid }?.let(::attachSurface)
        exoPlayer?.seekTo(position)
        if (wasPlaying) start()
    }
    
    internal fun retryWithFixedM3u8() {
        val url = initialM3uUrl ?: return
        
        CoroutineScope(Dispatchers.Main).launch {
            try {
                val fixedUrl = UrlInterceptor.fixMalformedM3u8(context, url)
                state.currentMediaUrl = fixedUrl
                
                exoPlayer?.apply {
                    setMediaItem(createMediaItem(fixedUrl))
                    prepare()
                    if (state.shouldPlayWhenReady) play()
                }
                state.isFixingM3u8 = false
            } catch (e: UrlInterceptor.NetworkBlockedException) {
                onBufferingListener?.invoke(false)
                state.isFixingM3u8 = false
                onErrorListener?.invoke(e.message ?: "Network connection failed", false)
            } catch (_: Exception) {
                onBufferingListener?.invoke(false)
                state.isFixingM3u8 = false
            }
        }
    }
    
    internal fun reloadOriginalUrl() {
        val url = initialM3uUrl ?: return
        state.hasTriedM3u8Fix = false
        
        exoPlayer?.apply {
            stop()
            clearMediaItems()
            setMediaItem(createMediaItem(url))
            prepare()
            if (state.shouldPlayWhenReady) play()
        }
    }
    
    internal fun retryWithSoftwareDecoder() {
        if (currentHardwareAcceleration) {
            val currentUrl = exoPlayer?.currentMediaItem?.localConfiguration?.uri?.toString()
            val currentPos = exoPlayer?.currentPosition ?: 0L
            val wasPlaying = exoPlayer?.isPlaying ?: false
            
            currentHardwareAcceleration = false
            release()
            createPlayer(false)
            
            currentUrl?.let {
                setDataSource(it, currentLicenseType, currentLicenseKey)
                exoPlayer?.seekTo(currentPos)
                if (wasPlaying) start()
            }
        }
    }
    
    fun start() {
        state.shouldPlayWhenReady = true
        exoPlayer?.let {
            val s = surface
            if (s != null && s.isValid) {
                it.setVideoSurface(s)
            }
            if (it.playbackState == androidx.media3.common.Player.STATE_IDLE) {
                it.prepare()
            }
            it.play()
        }
    }
    
    fun pause() {
        state.shouldPlayWhenReady = false
        exoPlayer?.pause()
    }
    
    fun stop() {
        exoPlayer?.stop()
        exoPlayer?.clearVideoSurface()
    }
    
    fun clearVideoSurface() {
        exoPlayer?.clearVideoSurface()
    }

    fun setHardwareAcceleration(enabled: Boolean) {
        if (currentHardwareAcceleration != enabled) {
            currentHardwareAcceleration = enabled
            val currentUrl = exoPlayer?.currentMediaItem?.localConfiguration?.uri?.toString()
            val currentPos = exoPlayer?.currentPosition ?: 0L
            val wasPlaying = exoPlayer?.isPlaying ?: false
            
            release()
            createPlayer(enabled)
            
            currentUrl?.let {
                setDataSource(it, currentLicenseType, currentLicenseKey)
                exoPlayer?.seekTo(currentPos)
                if (wasPlaying) start()
            }
        }
    }
    
    fun release() {
        cancelNetworkRetry(resetState = false)
        exoPlayer?.release()
        exoPlayer = null
    }
    
    val isPlaying: Boolean get() = exoPlayer?.isPlaying ?: false
    val currentPosition: Long get() = exoPlayer?.currentPosition ?: 0L
    val bufferedPosition: Long get() = exoPlayer?.bufferedPosition ?: 0L
    val duration: Long get() = exoPlayer?.duration?.takeIf { it != C.TIME_UNSET } ?: 0L
    
    fun getActualPlayingUrl(): String? = actualPlayingUrl
}
