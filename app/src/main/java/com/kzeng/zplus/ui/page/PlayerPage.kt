package com.kzeng.zplus.ui.page

import android.content.Intent
import android.graphics.Bitmap
import android.os.Build
import android.view.WindowManager
import android.view.TextureView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Favorite
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.core.content.ContextCompat
import com.kzeng.zplus.R
import com.kzeng.zplus.player.Media3Player
import com.kzeng.zplus.player.PlaybackService
import com.kzeng.zplus.player.HlsSourceRecorder
import com.kzeng.zplus.player.KodiUrlParser
import com.kzeng.zplus.util.ScreenshotSaver
import com.kzeng.zplus.util.common.PlayerConstants
import com.kzeng.zplus.ui.component.*
import com.kzeng.zplus.ui.theme.LegacyThemeBackground
import com.kzeng.zplus.util.manager.ChannelLibraryManager
import com.kzeng.zplus.util.manager.SettingsManager
import com.kzeng.zplus.viewmodel.PlayerViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.Job
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlayerPage(
    url: String,
    initialChannelUrl: String? = null,
    initialVideoTitle: String? = null,
    initialChannelId: String? = null,
    onBack: () -> Unit = {},
    viewModel: PlayerViewModel = viewModel(key = url)
) {
    PlayerPageContent(
        url = url,
        initialChannelUrl = initialChannelUrl,
        initialVideoTitle = initialVideoTitle,
        initialChannelId = initialChannelId,
        onBack = onBack,
        viewModel = viewModel
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PlayerPageContent(
    url: String,
    initialChannelUrl: String? = null,
    initialVideoTitle: String? = null,
    initialChannelId: String? = null,
    onBack: () -> Unit = {},
    viewModel: PlayerViewModel
) {
    val context = LocalContext.current
    val activity = context as? ComponentActivity
    val scope = rememberCoroutineScope()
    val lifecycleOwner = LocalLifecycleOwner.current
    var textureView by remember { mutableStateOf<TextureView?>(null) }
    var isRecording by remember { mutableStateOf(false) }
    var recordingStartedAt by remember { mutableLongStateOf(0L) }
    var recordingSeconds by remember { mutableLongStateOf(0L) }
    var recordingJob by remember { mutableStateOf<Job?>(null) }
    
    DisposableEffect(Unit) {
        PlaybackService.isPlayerPageActive = true
        activity?.window?.setSustainedPerformanceMode(true)
        val keepScreenOn = SettingsManager.getKeepScreenOn(context)
        if (keepScreenOn) {
            activity?.window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        onDispose {
            PlaybackService.isPlayerPageActive = false
            val serviceIntent = Intent(context, PlaybackService::class.java)
            context.stopService(serviceIntent)
            
            activity?.window?.setSustainedPerformanceMode(false)
            if (keepScreenOn) {
                activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
        }
    }
    
    val uiState by viewModel.uiState.collectAsState()
    val progressState by viewModel.progressState.collectAsState()
    val channelLibraryState by ChannelLibraryManager.state.collectAsState()
    val currentChannel = uiState.channels.find { it.url == uiState.currentChannelUrl }
    val isCurrentChannelFavorite = remember(channelLibraryState.channels, currentChannel) {
        ChannelLibraryManager.isFavorite(currentChannel)
    }
    val watchTimeTracker = viewModel.getWatchTimeTracker()
    
    var settingsVersion by remember { mutableIntStateOf(0) }
    
    LaunchedEffect(Unit) {
        ChannelLibraryManager.load(context)
        activity?.let { viewModel.initOrientationHelper(it) }
    }
    
    val isBackgroundPlayEnabled = remember(uiState.backgroundPlay) { uiState.backgroundPlay }
    
    var media3Player by remember { 
        mutableStateOf(viewModel.getOrCreatePlayer(isBackgroundPlayEnabled))
    }
    
    LaunchedEffect(media3Player, settingsVersion) {
        val decoderType = SettingsManager.getDecoderType(context)
        media3Player.setHardwareAcceleration(decoderType == 0)
        media3Player.refreshPlaybackSettings()
    }
    
    val isFullscreen = uiState.isFullscreen
    val listState = rememberLazyListState()
    var showPlayerSettings by remember { mutableStateOf(false) }
    var showEpgSidebar by remember { mutableStateOf(false) }
    
    val gestureState = rememberGestureControlState(context, activity)
    
    val originalBrightness = remember {
        activity?.window?.attributes?.screenBrightness?.takeIf { it >= 0 } ?: -1f
    }
    
    val configuration = LocalConfiguration.current
    var isInPictureInPictureMode by remember { mutableStateOf(false) }
    
    var pendingAutoPlay by remember { mutableStateOf(false) }
    
    LaunchedEffect(Unit) {
        viewModel.refreshPreferences()
    }
    
    var isPlayerClean by remember { mutableStateOf(false) }

    LaunchedEffect(isRecording, recordingStartedAt) {
        if (isRecording) {
            while (true) {
                recordingSeconds = ((System.currentTimeMillis() - recordingStartedAt) / 1000L).coerceAtLeast(0L)
                delay(1000)
            }
        } else {
            recordingSeconds = 0L
        }
    }

    LaunchedEffect(uiState.currentChannelUrl) {
        if (isRecording) {
            recordingJob?.cancel()
            isRecording = false
        }
    }

    LaunchedEffect(url) {
        media3Player.apply {
            stop()
            clearVideoSurface()
            exoPlayer?.clearMediaItems()
        }
        isPlayerClean = true
        viewModel.loadChannels(url, initialChannelUrl, initialChannelId, initialVideoTitle)
    }
    
    LaunchedEffect(url, uiState.currentChannelUrl) {
        if (uiState.currentChannelUrl.isNotEmpty()) {
            val currentMediaUrl = media3Player.exoPlayer?.currentMediaItem?.localConfiguration?.uri?.toString()
            val autoPlayEnabled = SettingsManager.getAutoPlay(context)
            
            if (currentMediaUrl != uiState.currentChannelUrl) {
                media3Player.setDataSource(
                    uiState.currentChannelUrl,
                    uiState.currentLicenseType,
                    uiState.currentLicenseKey
                )
                media3Player.updateMediaTitle(uiState.videoTitle)
                if (autoPlayEnabled || uiState.isPlaying) {
                    pendingAutoPlay = true
                    media3Player.start()
                }
            } else if (autoPlayEnabled && !media3Player.isPlaying) {
                media3Player.start()
            }
        }
    }
    
    LaunchedEffect(configuration) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val isPip = activity?.isInPictureInPictureMode == true
            if (isPip != isInPictureInPictureMode) {
                isInPictureInPictureMode = isPip
            }
        }
    }
    
    LaunchedEffect(uiState.shouldScrollToChannel, uiState.channels, uiState.currentChannelUrl) {
        if (uiState.shouldScrollToChannel && uiState.channels.isNotEmpty() && uiState.currentChannelUrl.isNotEmpty()) {
            val currentIndex = uiState.channels.indexOfFirst { it.url == uiState.currentChannelUrl }
            if (currentIndex >= 0) {
                listState.scrollToItem(currentIndex)
            }
            viewModel.clearScrollFlag()
        }
    }

    LaunchedEffect(uiState.videoTitle, uiState.currentChannelUrl, uiState.currentChannelId) {
        viewModel.saveHistory()
    }

    LaunchedEffect(uiState.isPlaying) {
        if (uiState.isPlaying) {
            viewModel.startWatchTimeTracking()
        } else {
            viewModel.stopWatchTimeTracking()
        }
    }

    LaunchedEffect(uiState.showControls, uiState.autoHideControls, uiState.isPlaying, uiState.isBuffering) {
        if (uiState.autoHideControls && uiState.showControls && uiState.isPlaying && !uiState.isBuffering) {
            delay(PlayerConstants.AUTO_HIDE_CONTROLS_DELAY_MS)
            viewModel.hideControls()
        }
    }

    LaunchedEffect(uiState.autoHideControls) {
        viewModel.showControls()
    }

    LaunchedEffect(uiState.isBuffering) {
        if (uiState.isBuffering) {
            viewModel.showControls()
        }
    }

    var wasPlayingBeforePause by remember { mutableStateOf(false) }

    DisposableEffect(lifecycleOwner, uiState.enablePip) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE -> {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        val isPip = activity?.isInPictureInPictureMode == true
                        isInPictureInPictureMode = isPip
                    }
                    viewModel.onAppBackground()
                }

                Lifecycle.Event.ON_RESUME -> {
                    val oldSettingsVersion = settingsVersion
                    viewModel.refreshPreferences()
                    settingsVersion = oldSettingsVersion + 1
                    
                    isInPictureInPictureMode = activity?.isInPictureInPictureMode == true
                    
                    viewModel.onAppForeground()
                    
                    val currentPos = media3Player.currentPosition
                    val buffered = media3Player.bufferedPosition
                    val dur = media3Player.duration
                    val isPlaying = media3Player.isPlaying
                    
                    viewModel.updatePlaybackState(isPlaying, currentPos, buffered, dur)
                }

                Lifecycle.Event.ON_STOP -> {
                    val backgroundPlay = SettingsManager.getBackgroundPlay(context)
                    val wasPipActive = isInPictureInPictureMode
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        val isPip = activity?.isInPictureInPictureMode == true
                        isInPictureInPictureMode = isPip
                        
                        if ((isPip || wasPipActive) && !backgroundPlay) {
                            media3Player.pause()
                            wasPlayingBeforePause = false
                            return@LifecycleEventObserver
                        }
                    }
                    if (!backgroundPlay && !isInPictureInPictureMode) {
                        wasPlayingBeforePause = media3Player.isPlaying
                        media3Player.pause()
                    } else if (backgroundPlay && PlaybackService.isPlayerPageActive) {
                        media3Player.exoPlayer?.let { player ->
                            PlaybackService.currentPlayer = player
                            PlaybackService.currentTitle = uiState.videoTitle
                            val currentChannel = uiState.channels.find { it.url == uiState.currentChannelUrl }
                            PlaybackService.currentChannel = currentChannel
                            val serviceIntent = Intent(context, PlaybackService::class.java)
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                                context.startForegroundService(serviceIntent)
                            } else {
                                context.startService(serviceIntent)
                            }
                        }
                    }
                }

                Lifecycle.Event.ON_START -> {
                    val backgroundPlay = SettingsManager.getBackgroundPlay(context)
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        val isPip = activity?.isInPictureInPictureMode == true
                        if (!isPip && isInPictureInPictureMode) {
                            wasPlayingBeforePause = false
                        }
                    }
                    if (!backgroundPlay && !isInPictureInPictureMode && wasPlayingBeforePause) {
                        pendingAutoPlay = true
                        wasPlayingBeforePause = false
                    } else if (backgroundPlay) {
                        val serviceIntent = Intent(context, PlaybackService::class.java)
                        context.stopService(serviceIntent)
                    }
                }

                else -> {}
            }
        }

        lifecycleOwner.lifecycle.addObserver(observer)

        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            viewModel.saveHistory(force = true)
            media3Player.pause()
            media3Player.attachSurface(null)
            viewModel.releaseOrientationHelper()
            activity?.window?.attributes = activity.window.attributes.apply {
                screenBrightness = originalBrightness
            }
        }
    }

    LaunchedEffect(isFullscreen) {
        activity?.window?.let { window ->
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                if (isFullscreen) {
                    window.insetsController?.hide(android.view.WindowInsets.Type.systemBars())
                    window.insetsController?.systemBarsBehavior = 
                        android.view.WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                } else {
                    window.insetsController?.show(android.view.WindowInsets.Type.systemBars())
                }
            }
        }
    }

    BackHandler(enabled = true) {
        if (isFullscreen) {
            val delay = viewModel.backToPortrait()
            if (delay > 0) {
                scope.launch {
                    delay(delay.toLong())
                }
            }
        } else {
            PlaybackService.isPlayerPageActive = false
            viewModel.saveHistory(force = true)
            media3Player.pause()
            onBack()
        }
    }

    var pendingStorageAction by remember { mutableStateOf<String?>(null) }
    val saveScreenshot: (Bitmap?) -> Unit = { bitmap ->
        if (bitmap == null) {
            Toast.makeText(context, R.string.screenshot_failed, Toast.LENGTH_SHORT).show()
        } else {
            scope.launch {
                val saved = runCatching { ScreenshotSaver.save(context, bitmap) }.getOrDefault(false)
                bitmap.recycle()
                Toast.makeText(context, if (saved) R.string.screenshot_saved else R.string.screenshot_failed, Toast.LENGTH_SHORT).show()
            }
        }
    }
    val startRecording: () -> Unit = {
        if (!uiState.currentLicenseType.isNullOrBlank()) {
            Toast.makeText(context, R.string.recording_failed, Toast.LENGTH_LONG).show()
        } else {
            val sourceUrl = uiState.currentChannelUrl
            val title = uiState.videoTitle
            recordingStartedAt = System.currentTimeMillis()
            isRecording = true
            recordingJob = scope.launch {
                try {
                    withContext(Dispatchers.IO) {
                        HlsSourceRecorder.record(
                            context,
                            sourceUrl,
                            title,
                            KodiUrlParser.extractUserAgent(sourceUrl)
                        ) { _, partial ->
                            Toast.makeText(
                                context,
                                if (partial) R.string.recording_saved_partial else R.string.recording_saved,
                                Toast.LENGTH_LONG
                            ).show()
                        }
                    }
                } catch (error: Exception) {
                    if (error !is kotlinx.coroutines.CancellationException) {
                        Toast.makeText(context, error.message ?: context.getString(R.string.recording_failed), Toast.LENGTH_LONG).show()
                    }
                } finally {
                    isRecording = false
                    recordingJob = null
                }
            }
        }
    }
    val storagePermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val action = pendingStorageAction
        pendingStorageAction = null
        if (granted) {
            when (action) {
                "screenshot" -> saveScreenshot(runCatching { textureView?.bitmap }.getOrNull())
                "recording" -> startRecording()
            }
        } else {
            Toast.makeText(context, R.string.storage_permission_required, Toast.LENGTH_LONG).show()
        }
    }
    val requestStorageAction: (String) -> Unit = { action ->
        val needsLegacyPermission = Build.VERSION.SDK_INT < Build.VERSION_CODES.Q &&
            ContextCompat.checkSelfPermission(context, android.Manifest.permission.WRITE_EXTERNAL_STORAGE) != android.content.pm.PackageManager.PERMISSION_GRANTED
        if (needsLegacyPermission) {
            pendingStorageAction = action
            storagePermissionLauncher.launch(android.Manifest.permission.WRITE_EXTERNAL_STORAGE)
        } else if (action == "screenshot") {
            saveScreenshot(runCatching { textureView?.bitmap }.getOrNull())
        } else if (action == "recording") {
            startRecording()
        }
    }

    LegacyThemeBackground(modifier = Modifier.fillMaxSize()) {
        Scaffold(
            modifier = Modifier.fillMaxSize()
        ) { paddingValues ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(if (isFullscreen) PaddingValues(0.dp) else paddingValues)
            ) {
                GestureControlEffects(
                    gestureState = gestureState,
                    onGestureStateChange = { gestureState.value = it }
                )

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(
                            if (isFullscreen) {
                                Modifier.fillMaxHeight()
                            } else {
                                Modifier.aspectRatio(16f / 9f)
                            }
                        )
                ) {
                    Row(
                        modifier = Modifier.fillMaxSize()
                    ) {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .gestureControlModifier(
                                    context = context,
                                    activity = activity,
                                    gestureState = gestureState,
                                    onGestureStateChange = { gestureState.value = it }
                                )
                                .clickable(
                                    indication = null,
                                    interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
                                ) {
                                    viewModel.toggleControls()
                                }
                        ) {
                            if (uiState.currentChannelUrl.isNotEmpty() && isPlayerClean) {
                                PlayerSurface(
                                    player = media3Player,
                                    aspectRatio = uiState.aspectRatio,
                                    mirrorFlip = uiState.mirrorFlip,
                                    onSurfaceReady = {
                                        if (pendingAutoPlay && !media3Player.isPlaying) {
                                            pendingAutoPlay = false
                                            media3Player.start()
                                        } else if (pendingAutoPlay) {
                                            pendingAutoPlay = false
                                        }
                                    },
                                    currentChannelUrl = uiState.currentChannelUrl,
                                    onTextureViewAvailable = { textureView = it }
                                )
                            }

                            if (uiState.isReconnecting || uiState.canRetryManually) {
                                Surface(
                                    modifier = Modifier.align(Alignment.Center),
                                    shape = MaterialTheme.shapes.medium,
                                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
                                    tonalElevation = 6.dp
                                ) {
                                    Column(
                                        modifier = Modifier.padding(16.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        if (uiState.isReconnecting) CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
                                        Text(
                                            text = if (uiState.canRetryManually) {
                                                stringResource(R.string.reconnect_failed)
                                            } else if (uiState.reconnectAttempt > 0) {
                                                stringResource(R.string.reconnecting_attempt, uiState.reconnectAttempt, Media3Player.MAX_NETWORK_RETRIES)
                                            } else {
                                                stringResource(R.string.reconnecting)
                                            },
                                            style = MaterialTheme.typography.bodyMedium
                                        )
                                        if (uiState.canRetryManually) {
                                            Button(onClick = viewModel::retryPlaybackNow) {
                                                Text(stringResource(R.string.retry_now))
                                            }
                                        }
                                    }
                                }
                            }
                            
                            val onPlayPauseClick = remember(uiState.isPlaying) {
                                {
                                    if (uiState.isPlaying) {
                                        media3Player.pause()
                                    } else {
                                        media3Player.start()
                                    }
                                }
                            }
                            
                            val onBackClick = remember(isFullscreen) {
                                {
                                    if (isFullscreen) {
                                        val delay = viewModel.backToPortrait()
                                        if (delay > 0) {
                                            scope.launch {
                                                delay(delay.toLong())
                                            }
                                        }
                                    } else {
                                        PlaybackService.isPlayerPageActive = false
                                        viewModel.saveHistory(force = true)
                                        onBack()
                                    }
                                }
                            }
                            
                            val onFullscreenClick = remember {
                                { viewModel.toggleFullscreen() }
                            }
                            
                            val onSettingsClick = remember {
                                { showPlayerSettings = true }
                            }
                            
                            val onEpgClick = remember {
                                { showEpgSidebar = !showEpgSidebar }
                            }
                            
                            androidx.compose.animation.AnimatedVisibility(
                                visible = uiState.showControls && !isInPictureInPictureMode,
                                enter = fadeIn(tween(100)),
                                exit = fadeOut(tween(100))
                            ) {
                                PlayerControlsOverlay(
                                    modifier = Modifier.fillMaxSize(),
                                    isPlaying = uiState.isPlaying,
                                    isFullscreen = isFullscreen,
                                    enablePip = uiState.enablePip,
                                    isBuffering = uiState.isBuffering,
                                    activity = activity,
                                    media3Player = media3Player,
                                    watchTimeTracker = watchTimeTracker,
                                    currentCycleDuration = progressState.currentCycleDuration,
                                    onCycleDurationChange = { viewModel.updateCycleDuration(it) },
                                    onPlayPauseClick = onPlayPauseClick,
                                    onBackClick = onBackClick,
                                    onFullscreenClick = onFullscreenClick,
                                    onSettingsClick = onSettingsClick,
                                    isLocked = uiState.isLocked,
                                    onLockChange = { viewModel.setLocked(it) },
                                    onEpgClick = onEpgClick,
                                    hasEpgData = uiState.channels.find { it.url == uiState.currentChannelUrl }?.epgPrograms?.isNotEmpty() == true,
                                    epgPrograms = uiState.channels.find { it.url == uiState.currentChannelUrl }?.epgPrograms ?: emptyList(),
                                    isRecording = isRecording,
                                    recordingSeconds = recordingSeconds,
                                    onCaptureScreenshot = { requestStorageAction("screenshot") },
                                    onRecordingToggle = {
                                        if (isRecording) {
                                            isRecording = false
                                            recordingJob?.cancel()
                                        } else {
                                            requestStorageAction("recording")
                                        }
                                    }
                                )
                            }

                            if (isRecording && !uiState.showControls) {
                                Surface(
                                    modifier = Modifier.align(Alignment.TopEnd).padding(8.dp),
                                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.88f),
                                    shape = MaterialTheme.shapes.small
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Box(
                                            modifier = Modifier.padding(start = 8.dp).size(10.dp)
                                                .background(androidx.compose.ui.graphics.Color.Red, androidx.compose.foundation.shape.CircleShape)
                                        )
                                        Text(
                                            text = "%02d:%02d".format(recordingSeconds / 60, recordingSeconds % 60),
                                            modifier = Modifier.padding(start = 6.dp),
                                            style = MaterialTheme.typography.labelMedium
                                        )
                                        IconButton(onClick = { isRecording = false; recordingJob?.cancel() }) {
                                            Icon(
                                                imageVector = Icons.Default.Stop,
                                                contentDescription = stringResource(R.string.stop_recording),
                                                tint = MaterialTheme.colorScheme.error
                                            )
                                        }
                                    }
                                }
                            }

                            VolumeIndicator(
                                show = gestureState.value.showVolumeIndicator,
                                value = gestureState.value.volumeIndicatorValue,
                                modifier = Modifier.align(Alignment.Center)
                            )

                            BrightnessIndicator(
                                show = gestureState.value.showBrightnessIndicator,
                                value = gestureState.value.brightnessIndicatorValue,
                                modifier = Modifier.align(Alignment.Center)
                            )
                        }
                        
                        if (isFullscreen) {
                            val currentChannel = uiState.channels.find { it.url == uiState.currentChannelUrl }
                            EpgSidebar(
                                visible = showEpgSidebar,
                                programs = currentChannel?.epgPrograms ?: emptyList(),
                                onDismiss = { showEpgSidebar = false }
                            )
                        }
                    }
                }

                if (!isFullscreen && !isInPictureInPictureMode) {
                    if (uiState.videoTitle.isNotEmpty()) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 4.dp, bottom = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = uiState.videoTitle,
                                style = MaterialTheme.typography.titleLarge,
                                modifier = Modifier.weight(1f)
                            )
                            IconButton(
                                onClick = {
                                    currentChannel?.let { channel ->
                                        scope.launch { ChannelLibraryManager.toggleFavorite(context, channel) }
                                    }
                                },
                                enabled = currentChannel != null
                            ) {
                                Icon(
                                    imageVector = if (isCurrentChannelFavorite) Icons.Outlined.Favorite else Icons.Outlined.FavoriteBorder,
                                    contentDescription = stringResource(if (isCurrentChannelFavorite) R.string.remove_favorite else R.string.add_favorite),
                                    tint = if (isCurrentChannelFavorite) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }

                    ChannelListSection(
                        channels = uiState.channels,
                        currentChannelUrl = uiState.currentChannelUrl,
                        actualPlayingUrl = uiState.actualPlayingUrl,
                        isLoadingChannels = uiState.isLoadingChannels,
                        listState = listState,
                        media3Player = media3Player,
                        isCurrentChannelFavorite = isCurrentChannelFavorite,
                        isFavoriteEnabled = currentChannel != null,
                        onToggleCurrentChannelFavorite = {
                            currentChannel?.let { channel ->
                                scope.launch { ChannelLibraryManager.toggleFavorite(context, channel) }
                            }
                        },
                        onChannelClick = { channel ->
                            viewModel.switchChannel(channel)
                        },
                        modifier = Modifier.fillMaxHeight()
                    )
                }
            }
        }

        if (showPlayerSettings && !isInPictureInPictureMode) {
            PlayerSettingsBottomSheet(
                enablePip = uiState.enablePip,
                backgroundPlay = uiState.backgroundPlay,
                aspectRatio = uiState.aspectRatio,
                mirrorFlip = uiState.mirrorFlip,
                onEnablePipChange = { viewModel.updateEnablePip(it) },
                onBackgroundPlayChange = { viewModel.updateBackgroundPlay(it) },
                onAspectRatioChange = { viewModel.updateAspectRatio(it) },
                onMirrorFlipChange = { viewModel.updateMirrorFlip(it) },
                onDismiss = { showPlayerSettings = false },
                availableQualities = uiState.availableQualities,
                currentQuality = uiState.currentQuality,
                onQualityChange = { viewModel.setVideoQuality(it) }
            )
        }
    }
}
