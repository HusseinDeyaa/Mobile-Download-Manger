package com.example.ui.components

import android.view.LayoutInflater
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AspectRatio
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.FullscreenExit
import androidx.compose.material.icons.rounded.List
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.ScreenRotation
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip

import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.example.R
import com.example.data.AspectMode
import com.example.data.PlaybackStatus
import com.example.data.TvChannel
import com.example.ui.theme.BrassLight
import com.example.ui.theme.BrassMid
import com.example.ui.theme.BrassTextOnGold
import com.example.ui.theme.CairoFamily
import com.example.ui.theme.CrtGlassBase
import com.example.ui.theme.CrtGlassEdge
import com.example.ui.theme.CrtOffGlass
import com.example.ui.theme.CrtPhosphorBright
import com.example.ui.theme.CrtPhosphorGreen
import com.example.ui.theme.CrtPhosphorMuted
import com.example.ui.theme.ShareTechMonoFamily
import com.example.ui.theme.StatusErrorRed
import com.example.ui.theme.TextSilver
import kotlinx.coroutines.delay

@OptIn(UnstableApi::class)
@Composable
fun CrtScreenView(
    player: Player,
    isPoweredOn: Boolean,
    activeChannel: TvChannel?,
    formattedChannelCode: String,
    displayedChannelNumber: Int,
    aspectMode: AspectMode,
    playbackStatus: PlaybackStatus,
    isPlaying: Boolean,
    errorMessage: String?,
    osdBanner: String?,
    isImmersiveMode: Boolean,
    onRetryStream: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSeekBy: (Long) -> Unit,
    onSeekTo: (Long) -> Unit,
    onExitImmersive: () -> Unit,
    onStepChannel: (Int) -> Unit,
    onCycleAspect: () -> Unit,
    onRotateScreen: () -> Unit,
    onOpenChannels: () -> Unit,
    modifier: Modifier = Modifier
) {
    // Exact HTML .crt-effect 450ms keyframe beam animation on power toggle
    var prevPower by remember { mutableStateOf<Boolean?>(null) }
    var activeCrtAnim by remember { mutableStateOf<Boolean?>(null) } // true=turningOn, false=turningOff
    val crtAnimProgress = remember { Animatable(0f) }

    LaunchedEffect(isPoweredOn) {
        val previous = prevPower
        prevPower = isPoweredOn
        if (previous != null && previous != isPoweredOn) {
            activeCrtAnim = isPoweredOn
            crtAnimProgress.snapTo(0f)
            crtAnimProgress.animateTo(
                targetValue = 1f,
                animationSpec = tween(
                    durationMillis = 450,
                    easing = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)
                )
            )
            activeCrtAnim = null
        }
    }

    var showPlayerControls by remember { mutableStateOf(false) }
    var interactionTick by remember { mutableLongStateOf(0L) }
    var currentPosMs by remember { mutableLongStateOf(0L) }
    var durationMs by remember { mutableLongStateOf(0L) }

    LaunchedEffect(showPlayerControls, interactionTick, activeChannel?.id, isPlaying) {
        if (showPlayerControls) {
            val deadline = System.currentTimeMillis() + 4000L
            while (showPlayerControls && System.currentTimeMillis() < deadline) {
                currentPosMs = player.currentPosition.coerceAtLeast(0L)
                durationMs = player.duration.takeIf { it > 0L } ?: 0L
                delay(350L)
            }
            showPlayerControls = false
        }
    }

    val screenShape = RoundedCornerShape(if (isImmersiveMode) 0.dp else 12.dp)

    Box(
        modifier = modifier
            .clip(screenShape)
            .background(if (isPoweredOn) Color.Black else CrtOffGlass)
            .border(
                width = if (isImmersiveMode) 0.dp else 1.5.dp,
                color = if (isImmersiveMode) Color.Transparent else Color(0xFF050606),
                shape = screenShape
            )
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null
            ) {
                if (isPoweredOn && (activeChannel != null || isImmersiveMode)) {
                    showPlayerControls = !showPlayerControls
                    if (showPlayerControls) {
                        interactionTick++
                    }
                }
            },
        contentAlignment = Alignment.Center
    ) {
        if (isPoweredOn) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        if (activeChannel != null) {
                            Brush.verticalGradient(listOf(Color.Black, Color.Black))
                        } else {
                            Brush.radialGradient(
                                colors = listOf(CrtGlassBase, CrtGlassEdge),
                                radius = 900f
                            )
                        }
                    ),
                contentAlignment = Alignment.Center
            ) {
                if (activeChannel != null) {
                    val videoModifier = when (aspectMode) {
                        AspectMode.RATIO_16_9 -> Modifier
                            .fillMaxWidth()
                            .aspectRatio(16f / 9f)
                        AspectMode.RATIO_4_3 -> Modifier
                            .fillMaxWidth()
                            .aspectRatio(4f / 3f)
                        else -> Modifier.fillMaxSize()
                    }
                    val resizeMode = when (aspectMode) {
                        AspectMode.FIT -> AspectRatioFrameLayout.RESIZE_MODE_FIT
                        AspectMode.FILL -> AspectRatioFrameLayout.RESIZE_MODE_FILL
                        AspectMode.ZOOM -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                        AspectMode.RATIO_16_9 -> AspectRatioFrameLayout.RESIZE_MODE_FILL
                        AspectMode.RATIO_4_3 -> AspectRatioFrameLayout.RESIZE_MODE_FILL
                    }

                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center
                    ) {
                        AndroidView(
                            factory = { ctx ->
                                val view = LayoutInflater.from(ctx)
                                    .inflate(R.layout.player_texture_view, null, false) as PlayerView
                                view.player = player
                                view.resizeMode = resizeMode
                                view
                            },
                            update = { view ->
                                if (view.player !== player) {
                                    view.player = player
                                }
                                if (view.resizeMode != resizeMode) {
                                    view.resizeMode = resizeMode
                                }
                            },
                            modifier = videoModifier
                        )
                    }

                    // Live Badge in Top Right (matching .live-badge)
                    if (isPlaying && durationMs <= 0L) {
                        Row(
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(horizontal = 14.dp, vertical = 12.dp)
                                .background(Color(0xE0C81919), RoundedCornerShape(8.dp))
                                .padding(horizontal = 7.dp, vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(6.dp)
                                    .background(Color.White, CircleShape)
                            )
                            Text(
                                text = "LIVE",
                                color = Color.White,
                                fontFamily = ShareTechMonoFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 10.sp
                            )
                        }
                    }

                    // Buffering / Loading overlay
                    if (playbackStatus == PlaybackStatus.BUFFERING || playbackStatus == PlaybackStatus.LOADING) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier
                                .background(Color.Black.copy(alpha = 0.55f), RoundedCornerShape(12.dp))
                                .padding(horizontal = 18.dp, vertical = 12.dp)
                        ) {
                            CircularProgressIndicator(
                                color = BrassMid,
                                strokeWidth = 2.5.dp,
                                modifier = Modifier.size(28.dp)
                            )
                            Text(
                                text = "LOADING STREAM...",
                                color = BrassLight,
                                fontFamily = ShareTechMonoFamily,
                                fontSize = 11.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    // Error overlay
                    if (playbackStatus == PlaybackStatus.ERROR) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier
                                .padding(20.dp)
                                .background(Color.Black.copy(alpha = 0.8f), RoundedCornerShape(12.dp))
                                .border(1.dp, StatusErrorRed.copy(alpha = 0.6f), RoundedCornerShape(12.dp))
                                .padding(16.dp)
                        ) {
                            Text(
                                text = "SIGNAL LOST",
                                color = StatusErrorRed,
                                fontFamily = ShareTechMonoFamily,
                                fontSize = 16.sp,
                                letterSpacing = 2.sp
                            )
                            Text(
                                text = errorMessage ?: "تعذر تشغيل البث لهذه القناة",
                                color = TextSilver,
                                fontFamily = CairoFamily,
                                fontSize = 12.sp,
                                textAlign = TextAlign.Center,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            Button(
                                onClick = onRetryStream,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = BrassLight,
                                    contentColor = BrassTextOnGold
                                ),
                                modifier = Modifier.height(40.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Refresh,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "إعادة المحاولة",
                                    fontFamily = CairoFamily,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 12.sp
                                )
                            }
                        }
                    }
                } else {
                    NoSignalCrtContent(displayedChannelNumber = displayedChannelNumber)
                }

                // Top-left permanent/OSD channel indicator
                val topLeftText = osdBanner ?: formattedChannelCode
                Text(
                    text = topLeftText,
                    style = TextStyle(
                        color = CrtPhosphorBright,
                        fontFamily = ShareTechMonoFamily,
                        fontSize = 14.sp,
                        letterSpacing = 1.2.sp,
                        shadow = Shadow(
                            color = CrtPhosphorGreen.copy(alpha = 0.8f),
                            blurRadius = 10f
                        )
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(horizontal = 14.dp, vertical = 12.dp)
                        .background(
                            color = if (osdBanner != null) Color.Black.copy(alpha = 0.52f) else Color.Transparent,
                            shape = RoundedCornerShape(6.dp)
                        )
                        .padding(horizontal = if (osdBanner != null) 8.dp else 0.dp, vertical = 2.dp)
                )
            }
        } else {
            // Powered OFF glass
            Text(
                text = "STANDBY",
                color = CrtPhosphorMuted.copy(alpha = 0.3f),
                fontFamily = ShareTechMonoFamily,
                fontSize = 12.sp,
                letterSpacing = 3.sp
            )
        }

        // Exact HTML CRT Power Beam Effect Overlay (.crt-effect.turning-on / .turning-off)
        val crtMode = activeCrtAnim
        if (crtMode != null) {
            val t = crtAnimProgress.value
            val (beamScaleX, beamScaleY, beamAlpha, beamColor) = if (!crtMode) {
                // turning-off keyframes: 0% -> 45% -> 75% -> 100%
                when {
                    t <= 0.45f -> {
                        val f = t / 0.45f
                        Quad(
                            lerpF(1f, 1.02f, f),
                            lerpF(1f, 0.015f, f),
                            lerpF(0.95f, 1f, f),
                            Color(0xFFE8F8FF)
                        )
                    }
                    t <= 0.75f -> {
                        val f = (t - 0.45f) / 0.30f
                        Quad(
                            lerpF(1.02f, 0.15f, f),
                            lerpF(0.015f, 0.012f, f),
                            lerpF(1f, 0.95f, f),
                            Color.White
                        )
                    }
                    else -> {
                        val f = (t - 0.75f) / 0.25f
                        Quad(
                            lerpF(0.15f, 0f, f),
                            lerpF(0.012f, 0f, f),
                            lerpF(0.95f, 0f, f),
                            Color.White
                        )
                    }
                }
            } else {
                // turning-on keyframes: 0% -> 30% -> 65% -> 100%
                when {
                    t <= 0.30f -> {
                        val f = t / 0.30f
                        Quad(
                            lerpF(0f, 0.20f, f),
                            lerpF(0f, 0.012f, f),
                            lerpF(0f, 1f, f),
                            Color.White
                        )
                    }
                    t <= 0.65f -> {
                        val f = (t - 0.30f) / 0.35f
                        Quad(
                            lerpF(0.20f, 1.02f, f),
                            lerpF(0.012f, 0.015f, f),
                            1f,
                            Color.White
                        )
                    }
                    else -> {
                        val f = (t - 0.65f) / 0.35f
                        Quad(
                            lerpF(1.02f, 1f, f),
                            lerpF(0.015f, 1f, f),
                            lerpF(1f, 0f, f),
                            Color(0xFFE8F8FF)
                        )
                    }
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        scaleX = beamScaleX.coerceAtLeast(0.001f)
                        scaleY = beamScaleY.coerceAtLeast(0.001f)
                        alpha = beamAlpha
                    }
                    .background(
                        Brush.radialGradient(
                            colors = listOf(Color.White, beamColor, Color(0xCCDCFFFF))
                        )
                    )
            )
        }

        // Tap-to-Show Player Transport & Fullscreen Controls
        AnimatedVisibility(
            visible = isPoweredOn && showPlayerControls && (activeChannel != null || isImmersiveMode),
            enter = fadeIn(tween(200)),
            exit = fadeOut(tween(250)),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(horizontal = 10.dp, vertical = 10.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(0xE00C0E0F), RoundedCornerShape(14.dp))
                    .border(1.dp, Color(0xFF666666), RoundedCornerShape(14.dp))
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                // Seek Bar if duration is known (e.g., local video / VOD stream)
                if (durationMs > 0L) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = formatDurationMs(currentPosMs),
                            color = TextSilver,
                            fontFamily = ShareTechMonoFamily,
                            fontSize = 10.sp
                        )
                        Slider(
                            value = (currentPosMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f),
                            onValueChange = { frac ->
                                interactionTick++
                                onSeekTo((frac * durationMs).toLong())
                            },
                            modifier = Modifier
                                .weight(1f)
                                .height(24.dp),
                            colors = SliderDefaults.colors(
                                thumbColor = BrassLight,
                                activeTrackColor = BrassMid,
                                inactiveTrackColor = Color(0xFF3E4044)
                            )
                        )
                        Text(
                            text = formatDurationMs(durationMs),
                            color = TextSilver,
                            fontFamily = ShareTechMonoFamily,
                            fontSize = 10.sp
                        )
                    }
                }

                // Transport buttons: Prev | -10s | Play/Pause | +10s | Next
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    IconButton(
                        onClick = {
                            interactionTick++
                            onStepChannel(-1)
                        },
                        modifier = Modifier.testTag("player_prev_channel")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.SkipPrevious,
                            contentDescription = "القناة السابقة",
                            tint = TextSilver
                        )
                    }
                    IconButton(
                        onClick = {
                            interactionTick++
                            onSeekBy(-10_000L)
                        },
                        modifier = Modifier.testTag("player_rewind_10")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Replay10,
                            contentDescription = "ترجيع 10 ثواني",
                            tint = TextSilver
                        )
                    }
                    IconButton(
                        onClick = {
                            interactionTick++
                            onTogglePlayPause()
                        },
                        modifier = Modifier
                            .size(44.dp)
                            .background(BrassMid.copy(alpha = 0.22f), CircleShape)
                            .border(1.dp, BrassLight, CircleShape)
                            .testTag("player_play_pause")
                    ) {
                        Icon(
                            imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            contentDescription = if (isPlaying) "إيقاف مؤقت" else "تشغيل",
                            tint = BrassLight,
                            modifier = Modifier.size(26.dp)
                        )
                    }
                    IconButton(
                        onClick = {
                            interactionTick++
                            onSeekBy(10_000L)
                        },
                        modifier = Modifier.testTag("player_forward_10")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Forward10,
                            contentDescription = "تقديم 10 ثواني",
                            tint = TextSilver
                        )
                    }
                    IconButton(
                        onClick = {
                            interactionTick++
                            onStepChannel(1)
                        },
                        modifier = Modifier.testTag("player_next_channel")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.SkipNext,
                            contentDescription = "القناة التالية",
                            tint = TextSilver
                        )
                    }
                }

                // Extra tools row in Fullscreen / Landscape Mode
                if (isImmersiveMode) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        MiniOverlayPill(
                            text = "القنوات",
                            icon = Icons.Rounded.List,
                            onClick = {
                                interactionTick++
                                onOpenChannels()
                            }
                        )
                        MiniOverlayPill(
                            text = "الأبعاد",
                            icon = Icons.Rounded.AspectRatio,
                            onClick = {
                                interactionTick++
                                onCycleAspect()
                            }
                        )
                        MiniOverlayPill(
                            text = "تدوير",
                            icon = Icons.Rounded.ScreenRotation,
                            onClick = {
                                interactionTick++
                                onRotateScreen()
                            }
                        )
                        MiniOverlayPill(
                            text = "خروج",
                            icon = Icons.Rounded.FullscreenExit,
                            onClick = onExitImmersive
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MiniOverlayPill(
    text: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(12.dp))
            .background(Color(0xFF232729))
            .border(1.dp, Color(0xFF666666), RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 9.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = text,
            tint = Color(0xFFF5E1A4),
            modifier = Modifier.size(14.dp)
        )
        Text(
            text = text,
            color = Color(0xFFF5E1A4),
            fontFamily = CairoFamily,
            fontWeight = FontWeight.Bold,
            fontSize = 11.sp
        )
    }
}

@Composable
private fun NoSignalCrtContent(displayedChannelNumber: Int) {
    val phosphorGlow = Shadow(
        color = CrtPhosphorGreen.copy(alpha = 0.65f),
        blurRadius = 14f
    )
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
        modifier = Modifier.padding(horizontal = 20.dp)
    ) {
        Text(
            text = "NO SIGNAL",
            style = TextStyle(
                color = CrtPhosphorBright,
                fontFamily = ShareTechMonoFamily,
                fontSize = 26.sp,
                letterSpacing = 3.sp,
                shadow = phosphorGlow
            ),
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.height(10.dp))
        Text(
            text = "IMPORT M3U FILE OR PLAYLIST URL",
            style = TextStyle(
                color = CrtPhosphorGreen.copy(alpha = 0.9f),
                fontFamily = ShareTechMonoFamily,
                fontSize = 13.sp,
                letterSpacing = 1.5.sp,
                shadow = phosphorGlow
            ),
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = "CHANNEL ${displayedChannelNumber.toString().padStart(2, '0')}",
            style = TextStyle(
                color = CrtPhosphorMuted,
                fontFamily = ShareTechMonoFamily,
                fontSize = 12.sp,
                letterSpacing = 1.5.sp
            ),
            textAlign = TextAlign.Center
        )
    }
}

private data class Quad(
    val sx: Float,
    val sy: Float,
    val alpha: Float,
    val color: Color
)

private fun lerpF(start: Float, stop: Float, fraction: Float): Float =
    start + (stop - start) * fraction

private fun formatDurationMs(ms: Long): String {
    val totalSeconds = (ms / 1000L).coerceAtLeast(0L)
    val minutes = totalSeconds / 60L
    val seconds = totalSeconds % 60L
    return "${minutes.toString().padStart(2, '0')}:${seconds.toString().padStart(2, '0')}"
}
