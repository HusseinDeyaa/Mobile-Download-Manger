package com.example.ui

import android.Manifest
import android.app.Activity
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AspectRatio
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SaveAlt
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.ads.UnityAdsManager
import com.example.ads.UnityBannerAd
import com.example.data.PlaybackStatus
import com.example.ui.components.BrassActionButton
import com.example.ui.components.BrassVolumeSlider
import com.example.ui.components.ChannelsBottomSheet
import com.example.ui.components.CrtScreenView
import com.example.ui.components.GoldOutlineActionButton
import com.example.ui.components.PlaylistUrlDialog
import com.example.ui.components.PowerSwitchModule
import com.example.ui.components.RotaryKnob
import com.example.ui.components.SpeakerGrilleBar
import com.example.ui.components.TactileHardwareButton
import com.example.ui.theme.BrassAccentText
import com.example.ui.theme.BrassMid
import com.example.ui.theme.ChakraPetchFamily
import com.example.ui.theme.CrtPhosphorGreen
import com.example.ui.theme.ShareTechMonoFamily
import com.example.ui.theme.StatusErrorRed
import com.example.ui.theme.TextDimLabel
import com.example.ui.theme.TextEngraved
import com.example.ui.theme.TextSilver
import com.example.ui.theme.TvBackgroundOuter
import com.example.ui.theme.TvChassisPanel
import com.example.ui.theme.TvChassisSurface
import com.example.ui.theme.TvGrooveBorder
import kotlin.math.abs

@Composable
fun TvScreen(viewModel: TvViewModel) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val view = LocalView.current
    val activity = context as? Activity
    val configuration = LocalConfiguration.current
    val isConfigLandscape = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE

    var showUrlDialog by remember { mutableStateOf(false) }
    var showChannelsSheet by remember { mutableStateOf(false) }
    var channelKnobVisualAngle by remember { mutableFloatStateOf(-120f) }
    var channelDragAccumulator by remember { mutableFloatStateOf(0f) }

    val isImmersiveMode = state.isZoomedFullscreen || isConfigLandscape

    LaunchedEffect(isConfigLandscape) {
        viewModel.syncOrientation(isConfigLandscape)
    }

    // Hide top status bar & bottom navigation bar in Landscape / Fullscreen mode
    DisposableEffect(isImmersiveMode, activity, view) {
        val window = activity?.window
        if (window != null) {
            val controller = WindowCompat.getInsetsController(window, view)
            controller.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            if (isImmersiveMode) {
                controller.hide(WindowInsetsCompat.Type.systemBars())
            } else {
                controller.show(WindowInsetsCompat.Type.systemBars())
            }
        }
        onDispose { }
    }

    LaunchedEffect(state.playlistError) {
        val err = state.playlistError
        if (err != null && !showUrlDialog) {
            Toast.makeText(context, err, Toast.LENGTH_LONG).show()
            viewModel.clearPlaylistError()
        }
    }

    LaunchedEffect(state.saveMessage) {
        val msg = state.saveMessage
        if (msg != null) {
            Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
            viewModel.clearSaveMessage()
        }
    }

    val m3uFileLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            viewModel.loadPlaylistFromUri(uri)
        }
    }

    val legacyWritePermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { _ ->
        viewModel.saveCurrentPlaylistAsTxt()
    }

    val launchFilePickerWithAd = {
        UnityAdsManager.showInterstitialThen(activity) {
            m3uFileLauncher.launch(
                arrayOf(
                    "audio/x-mpegurl",
                    "application/vnd.apple.mpegurl",
                    "audio/mpegurl",
                    "text/plain",
                    "*/*"
                )
            )
        }
    }

    val openUrlDialogWithAd = {
        UnityAdsManager.showInterstitialThen(activity) {
            viewModel.clearPlaylistError()
            showUrlDialog = true
        }
    }

    val savePlaylistAction = {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED
        ) {
            legacyWritePermissionLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        } else {
            viewModel.saveCurrentPlaylistAsTxt()
        }
    }

    val toggleOrientation = {
        val target = if (isConfigLandscape) {
            ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        } else {
            ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
        }
        activity?.requestedOrientation = target
    }

    val exitImmersiveAction = {
        if (state.isZoomedFullscreen) {
            viewModel.setZoomFullscreen(false)
        }
        if (isConfigLandscape) {
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        }
    }

    BackHandler(enabled = isImmersiveMode) {
        exitImmersiveAction()
    }

    Scaffold(
        containerColor = TvBackgroundOuter,
        contentWindowInsets = if (isImmersiveMode) {
            WindowInsets(0, 0, 0, 0)
        } else {
            WindowInsets.safeDrawing
        }
    ) { innerPadding ->
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(Color(0xFF171310), TvBackgroundOuter, Color(0xFF0A0A0B))
                    )
                )
                .padding(innerPadding),
            contentAlignment = Alignment.Center
        ) {
            if (isImmersiveMode) {
                // Fullscreen / Landscape Immersive Player (100% full screen)
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black)
                ) {
                    CrtScreenView(
                        player = viewModel.player,
                        isPoweredOn = state.isPoweredOn,
                        activeChannel = state.activeChannel,
                        formattedChannelCode = state.formattedChannelCode,
                        displayedChannelNumber = state.displayedChannelNumber,
                        aspectMode = state.aspectMode,
                        playbackStatus = state.playbackStatus,
                        isPlaying = state.isPlaying,
                        errorMessage = state.errorMessage,
                        osdBanner = state.osdBanner,
                        isImmersiveMode = true,
                        onRetryStream = { viewModel.retryCurrentStream() },
                        onTogglePlayPause = { viewModel.togglePlayPause() },
                        onSeekBy = { viewModel.seekBy(it) },
                        onSeekTo = { viewModel.seekTo(it) },
                        onExitImmersive = exitImmersiveAction,
                        onStepChannel = { delta ->
                            channelKnobVisualAngle += delta * 28f
                            viewModel.stepChannel(delta)
                        },
                        onCycleAspect = { viewModel.cycleAspectMode() },
                        onRotateScreen = toggleOrientation,
                        onOpenChannels = { showChannelsSheet = true },
                        modifier = Modifier.fillMaxSize()
                    )
                }
            } else {
                // Portrait Mode: Edge-to-Edge Fullscreen Chassis + 16:9 Screen + Unity Banner
                Column(
                    modifier = Modifier.fillMaxSize(),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {

                    TvOuterChassis(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .verticalScroll(rememberScrollState())
                                .padding(horizontal = 8.dp, vertical = 8.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            CrtScreenView(
                                player = viewModel.player,
                                isPoweredOn = state.isPoweredOn,
                                activeChannel = state.activeChannel,
                                formattedChannelCode = state.formattedChannelCode,
                                displayedChannelNumber = state.displayedChannelNumber,
                                aspectMode = state.aspectMode,
                                playbackStatus = state.playbackStatus,
                                isPlaying = state.isPlaying,
                                errorMessage = state.errorMessage,
                                osdBanner = state.osdBanner,
                                isImmersiveMode = false,
                                onRetryStream = { viewModel.retryCurrentStream() },
                                onTogglePlayPause = { viewModel.togglePlayPause() },
                                onSeekBy = { viewModel.seekBy(it) },
                                onSeekTo = { viewModel.seekTo(it) },
                                onExitImmersive = exitImmersiveAction,
                                onStepChannel = { delta ->
                                    channelKnobVisualAngle += delta * 28f
                                    viewModel.stepChannel(delta)
                                },
                                onCycleAspect = { viewModel.cycleAspectMode() },
                                onRotateScreen = toggleOrientation,
                                onOpenChannels = { showChannelsSheet = true },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .aspectRatio(16f / 9f)
                            )

                            Spacer(modifier = Modifier.height(8.dp))

                            TvControlDeck(
                                state = state,
                                channelKnobAngle = channelKnobVisualAngle,
                                onRotateChannelKnob = { deltaDeg ->
                                    channelKnobVisualAngle += deltaDeg
                                    channelDragAccumulator += deltaDeg
                                    if (abs(channelDragAccumulator) >= 28f) {
                                        val step = if (channelDragAccumulator > 0f) 1 else -1
                                        viewModel.stepChannel(step)
                                        channelDragAccumulator = 0f
                                    }
                                },
                                onStepChannel = { delta ->
                                    channelKnobVisualAngle += delta * 28f
                                    viewModel.stepChannel(delta)
                                },
                                onRotateVolumeKnob = { deltaDeg ->
                                    viewModel.setVolume(state.volume + (deltaDeg / 270f))
                                },
                                onSetVolume = { viewModel.setVolume(it) },
                                onStepVolume = { viewModel.stepVolume(it) },
                                onTogglePower = { viewModel.togglePower() },
                                onRotateOrientation = toggleOrientation,
                                onToggleZoom = { viewModel.toggleZoomFullscreen() },
                                onCycleAspect = { viewModel.cycleAspectMode() },
                                onSavePlaylist = savePlaylistAction,
                                onPickM3uFile = launchFilePickerWithAd,
                                onOpenUrlDialog = openUrlDialogWithAd,
                                onOpenChannels = { showChannelsSheet = true }
                            )
                        }
                    }

                    // Unity Banner Ad at bottom of main app (collapses when unloaded)
                    UnityBannerAd(
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }
    }

    if (showUrlDialog) {
        PlaylistUrlDialog(
            initialUrl = state.lastPlaylistUrl,
            savedSources = state.savedSources,
            isLoading = state.isLoadingPlaylist,
            errorMessage = state.playlistError,
            onDismiss = {
                viewModel.clearPlaylistError()
                showUrlDialog = false
            },
            onSubmitUrl = { url ->
                viewModel.loadPlaylistFromUrl(url) {
                    showUrlDialog = false
                }
            }
        )
    }

    if (showChannelsSheet) {
        ChannelsBottomSheet(
            channels = state.channels,
            currentChannelIndex = state.currentChannelIndex,
            onSelectChannel = { index -> viewModel.selectChannel(index) },
            onPickM3uFile = launchFilePickerWithAd,
            onOpenUrlDialog = openUrlDialogWithAd,
            onClearPlaylist = { viewModel.clearPlaylist() },
            onDismiss = { showChannelsSheet = false }
        )
    }
}

@Composable
private fun TvOuterChassis(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(Color(0xFF1F2124), Color(0xFF191A1D), Color(0xFF141517))
                )
            )
    ) {
        content()
    }
}

@Composable
private fun TvControlDeck(
    state: TvUiState,
    channelKnobAngle: Float,
    onRotateChannelKnob: (Float) -> Unit,
    onStepChannel: (Int) -> Unit,
    onRotateVolumeKnob: (Float) -> Unit,
    onSetVolume: (Float) -> Unit,
    onStepVolume: (Float) -> Unit,
    onTogglePower: () -> Unit,
    onRotateOrientation: () -> Unit,
    onToggleZoom: () -> Unit,
    onCycleAspect: () -> Unit,
    onSavePlaylist: () -> Unit,
    onPickM3uFile: () -> Unit,
    onOpenUrlDialog: () -> Unit,
    onOpenChannels: () -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = TvChassisSurface,
        border = BorderStroke(1.dp, TvGrooveBorder)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 9.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // TV Brand Nameplate
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = stringResource(R.string.tv_brand),
                    color = TextSilver,
                    fontFamily = ChakraPetchFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 18.sp,
                    letterSpacing = 5.sp
                )
                Text(
                    text = stringResource(R.string.tv_subtitle),
                    color = TextDimLabel,
                    fontFamily = ShareTechMonoFamily,
                    fontSize = 8.5.sp,
                    letterSpacing = 2.sp
                )
            }

            // Dual Control Panels: CHANNEL | VOLUME
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(IntrinsicSize.Max),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Surface(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                    shape = RoundedCornerShape(10.dp),
                    color = TvChassisPanel,
                    border = BorderStroke(1.dp, TvGrooveBorder)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 8.dp, vertical = 8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = stringResource(R.string.channel_label),
                            color = TextEngraved,
                            fontFamily = ShareTechMonoFamily,
                            fontSize = 10.5.sp,
                            letterSpacing = 2.sp
                        )

                        Spacer(modifier = Modifier.height(4.dp))

                        RotaryKnob(
                            angleDegrees = channelKnobAngle,
                            contentDesc = "مقبض تغيير القنوات",
                            testTagName = "channel_knob",
                            size = 58.dp,
                            onRotateDelta = onRotateChannelKnob,
                            onTapStep = { onStepChannel(1) }
                        )

                        Spacer(modifier = Modifier.height(4.dp))

                        Text(
                            text = state.formattedChannelCode,
                            color = TextSilver,
                            fontFamily = ShareTechMonoFamily,
                            fontSize = 13.5.sp,
                            letterSpacing = 1.5.sp
                        )

                        Spacer(modifier = Modifier.height(4.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            TactileHardwareButton(
                                text = "CH -",
                                testTagName = "ch_minus_button",
                                onClick = { onStepChannel(-1) },
                                modifier = Modifier.weight(1f)
                            )
                            TactileHardwareButton(
                                text = "CH +",
                                testTagName = "ch_plus_button",
                                onClick = { onStepChannel(1) },
                                modifier = Modifier.weight(1f)
                            )
                        }

                        Spacer(modifier = Modifier.height(4.dp))

                        Text(
                            text = stringResource(R.string.turn_to_change),
                            color = TextDimLabel,
                            fontFamily = ShareTechMonoFamily,
                            fontSize = 8.5.sp,
                            letterSpacing = 1.sp
                        )
                    }
                }

                Surface(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                    shape = RoundedCornerShape(10.dp),
                    color = TvChassisPanel,
                    border = BorderStroke(1.dp, TvGrooveBorder)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 8.dp, vertical = 8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = stringResource(R.string.volume_label),
                            color = TextEngraved,
                            fontFamily = ShareTechMonoFamily,
                            fontSize = 10.5.sp,
                            letterSpacing = 2.sp
                        )

                        Spacer(modifier = Modifier.height(3.dp))

                        RotaryKnob(
                            angleDegrees = -135f + state.volume * 270f,
                            contentDesc = "مقبض التحكم بمستوى الصوت",
                            testTagName = "volume_knob",
                            size = 58.dp,
                            onRotateDelta = onRotateVolumeKnob,
                            onTapStep = { onStepVolume(0.1f) }
                        )

                        Spacer(modifier = Modifier.height(3.dp))

                        Text(
                            text = "${state.volumePercent}%",
                            color = TextSilver,
                            fontFamily = ShareTechMonoFamily,
                            fontSize = 13.5.sp,
                            letterSpacing = 1.sp
                        )

                        Spacer(modifier = Modifier.height(3.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            TactileHardwareButton(
                                text = "-",
                                testTagName = "vol_minus_button",
                                onClick = { onStepVolume(-0.1f) },
                                modifier = Modifier.weight(1f)
                            )
                            TactileHardwareButton(
                                text = "+",
                                testTagName = "vol_plus_button",
                                onClick = { onStepVolume(0.1f) },
                                modifier = Modifier.weight(1f)
                            )
                        }

                        BrassVolumeSlider(
                            volume = state.volume,
                            onVolumeChange = onSetVolume
                        )
                    }
                }
            }

            // Center Power Module
            PowerSwitchModule(
                isPoweredOn = state.isPoweredOn,
                onTogglePower = onTogglePower
            )

            // Utility Controls Row: تدوير | تكبير | الأبعاد | حفظ
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                TactileHardwareButton(
                    text = stringResource(R.string.btn_rotate),
                    icon = Icons.Rounded.Refresh,
                    isArabic = true,
                    isActive = state.isLandscape,
                    testTagName = "rotate_button",
                    pressedScale = 0.94f,
                    onClick = onRotateOrientation,
                    modifier = Modifier.weight(1f)
                )
                TactileHardwareButton(
                    text = stringResource(R.string.btn_zoom),
                    icon = Icons.Rounded.Fullscreen,
                    isArabic = true,
                    isActive = state.isZoomedFullscreen,
                    testTagName = "zoom_button",
                    pressedScale = 0.94f,
                    onClick = onToggleZoom,
                    modifier = Modifier.weight(1f)
                )
                TactileHardwareButton(
                    text = stringResource(R.string.btn_aspect),
                    icon = Icons.Rounded.AspectRatio,
                    isArabic = true,
                    testTagName = "aspect_button",
                    pressedScale = 0.94f,
                    onClick = onCycleAspect,
                    modifier = Modifier.weight(1f)
                )
                TactileHardwareButton(
                    text = stringResource(R.string.btn_save_playlist),
                    icon = Icons.Rounded.SaveAlt,
                    isArabic = true,
                    isActive = state.channels.isNotEmpty(),
                    testTagName = "save_playlist_button",
                    pressedScale = 0.94f,
                    onClick = onSavePlaylist,
                    modifier = Modifier.weight(1f)
                )
            }

            // Speaker Grille Separator
            SpeakerGrilleBar()

            // Bottom Action Row: ملف M3U | رابط قائمة | القنوات (N)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                BrassActionButton(
                    text = stringResource(R.string.btn_m3u_file),
                    icon = Icons.Rounded.Folder,
                    testTagName = "m3u_file_button",
                    onClick = onPickM3uFile,
                    modifier = Modifier.weight(1f)
                )
                BrassActionButton(
                    text = stringResource(R.string.btn_playlist_url),
                    icon = Icons.Rounded.Public,
                    testTagName = "playlist_url_button",
                    onClick = onOpenUrlDialog,
                    modifier = Modifier.weight(1f)
                )
                GoldOutlineActionButton(
                    text = stringResource(R.string.btn_channels_format, state.channels.size),
                    icon = Icons.Rounded.Tv,
                    testTagName = "channels_button",
                    onClick = onOpenChannels,
                    modifier = Modifier.weight(1f)
                )
            }

            // Status Readout Footer
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(1.dp)
            ) {
                val channelFooter = state.activeChannel?.let {
                    "${it.number.toString().padStart(2, '0')} - ${it.name}"
                } ?: stringResource(R.string.no_channel_loaded)

                Text(
                    text = channelFooter,
                    color = TextDimLabel,
                    fontFamily = ShareTechMonoFamily,
                    fontSize = 10.5.sp,
                    letterSpacing = 1.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center
                )

                val (statusText, statusColor) = when {
                    state.isLoadingPlaylist -> "LOADING PLAYLIST..." to BrassAccentText
                    !state.isPoweredOn -> "TV OFF" to TextDimLabel
                    state.playbackStatus == PlaybackStatus.PLAYING -> "PLAYING" to CrtPhosphorGreen
                    state.playbackStatus == PlaybackStatus.BUFFERING ||
                        state.playbackStatus == PlaybackStatus.LOADING -> "CONNECTING..." to BrassAccentText
                    state.playbackStatus == PlaybackStatus.ERROR -> "ERROR" to StatusErrorRed
                    else -> stringResource(R.string.status_ready) to BrassMid
                }

                Text(
                    text = statusText,
                    color = statusColor,
                    fontFamily = ShareTechMonoFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 10.5.sp,
                    letterSpacing = 1.5.sp
                )
            }
        }
    }
}