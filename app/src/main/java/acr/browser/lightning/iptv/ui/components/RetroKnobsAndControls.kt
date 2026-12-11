package com.example.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.BrassAccentText
import com.example.ui.theme.BrassDark
import com.example.ui.theme.BrassLight
import com.example.ui.theme.BrassMid
import com.example.ui.theme.BrassTextOnGold
import com.example.ui.theme.CairoFamily
import com.example.ui.theme.ChakraPetchFamily
import com.example.ui.theme.KeycapBorder
import com.example.ui.theme.KeycapBottom
import com.example.ui.theme.KeycapTop
import com.example.ui.theme.PowerLedDim
import com.example.ui.theme.PowerLedGlow
import com.example.ui.theme.TextDimLabel
import com.example.ui.theme.TextEngraved
import com.example.ui.theme.TextSilver
import com.example.ui.theme.TvBezelShadow
import com.example.ui.theme.TvChassisDark
import com.example.ui.theme.TvGrooveBorder
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

@Composable
fun RotaryKnob(
    angleDegrees: Float,
    contentDesc: String,
    testTagName: String,
    modifier: Modifier = Modifier,
    size: Dp = 62.dp,
    onRotateDelta: (Float) -> Unit,
    onTapStep: () -> Unit
) {
    val haptic = LocalHapticFeedback.current
    val animatedAngle by animateFloatAsState(
        targetValue = angleDegrees,
        animationSpec = spring(stiffness = 600f),
        label = "knob_angle"
    )
    var accumulatedAngle by remember { mutableFloatStateOf(0f) }

    Box(
        modifier = modifier
            .size(size)
            .minimumInteractiveComponentSize()
            .testTag(testTagName)
            .semantics { contentDescription = contentDesc }
            .clip(CircleShape)
            .clickable {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onTapStep()
            }
            .pointerInput(Unit) {
                var lastAngle = 0f
                var hasLast = false
                detectDragGestures(
                    onDragStart = { startOffset ->
                        val cx = this.size.width / 2f
                        val cy = this.size.height / 2f
                        lastAngle = atan2(startOffset.y - cy, startOffset.x - cx) * (180f / PI.toFloat())
                        hasLast = true
                        accumulatedAngle = 0f
                    },
                    onDragEnd = { hasLast = false },
                    onDragCancel = { hasLast = false },
                    onDrag = { change, dragAmount ->
                        change.consume()
                        val cx = this.size.width / 2f
                        val cy = this.size.height / 2f
                        val pos = change.position
                        val currentAngle = atan2(pos.y - cy, pos.x - cx) * (180f / PI.toFloat())
                        if (hasLast) {
                            var delta = currentAngle - lastAngle
                            if (delta > 180f) delta -= 360f
                            if (delta < -180f) delta += 360f
                            val dist = kotlin.math.hypot(pos.x - cx, pos.y - cy)
                            val effectiveDelta = if (dist < 10f) dragAmount.x * 1.4f else delta
                            onRotateDelta(effectiveDelta)
                            accumulatedAngle += kotlin.math.abs(effectiveDelta)
                            if (accumulatedAngle >= 24f) {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                accumulatedAngle = 0f
                            }
                        }
                        lastAngle = currentAngle
                    }
                )
            },
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.size(size)) {
            val center = Offset(this.size.width / 2f, this.size.height / 2f)
            val outerR = this.size.minDimension / 2f

            drawCircle(
                color = TvBezelShadow,
                radius = outerR,
                center = center
            )

            val teethCount = 28
            for (i in 0 until teethCount) {
                val theta = (i * (360f / teethCount)) * (PI / 180.0)
                val pStart = Offset(
                    center.x + (outerR * 0.72f) * cos(theta).toFloat(),
                    center.y + (outerR * 0.72f) * sin(theta).toFloat()
                )
                val pEnd = Offset(
                    center.x + (outerR * 0.94f) * cos(theta).toFloat(),
                    center.y + (outerR * 0.94f) * sin(theta).toFloat()
                )
                drawLine(
                    color = if (i % 2 == 0) Color(0xFF6B6F76) else Color(0xFF282A2E),
                    start = pStart,
                    end = pEnd,
                    strokeWidth = 2.5f,
                    cap = StrokeCap.Round
                )
            }

            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        Color(0xFF4B4E54),
                        Color(0xFF2C2E32),
                        Color(0xFF191A1C)
                    ),
                    center = Offset(center.x - outerR * 0.14f, center.y - outerR * 0.14f),
                    radius = outerR * 0.8f
                ),
                radius = outerR * 0.74f,
                center = center
            )

            drawCircle(
                color = Color(0xFF5D6168),
                radius = outerR * 0.73f,
                center = center,
                style = Stroke(width = 1.4f)
            )

            val rad = (animatedAngle - 90f) * (PI / 180.0)
            val needleStart = Offset(
                center.x + (outerR * 0.18f) * cos(rad).toFloat(),
                center.y + (outerR * 0.18f) * sin(rad).toFloat()
            )
            val needleEnd = Offset(
                center.x + (outerR * 0.66f) * cos(rad).toFloat(),
                center.y + (outerR * 0.66f) * sin(rad).toFloat()
            )
            drawLine(
                color = TextSilver,
                start = needleStart,
                end = needleEnd,
                strokeWidth = 4.6f,
                cap = StrokeCap.Round
            )
        }
    }
}

@Composable
fun TactileHardwareButton(
    text: String,
    testTagName: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    isArabic: Boolean = false,
    textColor: Color = TextSilver,
    isActive: Boolean = false,
    pressedScale: Float = 0.92f
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressed) pressedScale else 1f,
        animationSpec = tween(durationMillis = 85),
        label = "btn_scale"
    )
    val borderColor by animateColorAsState(
        targetValue = if (isActive) BrassMid else KeycapBorder,
        animationSpec = tween(durationMillis = 120),
        label = "btn_border"
    )

    Surface(
        modifier = modifier
            .height(48.dp)
            .scale(scale)
            .testTag(testTagName)
            .shadow(elevation = if (isPressed) 0.dp else 4.dp, shape = RoundedCornerShape(8.dp))
            .clip(RoundedCornerShape(8.dp))
            .clickable(
                interactionSource = interactionSource,
                indication = androidx.compose.material3.ripple(color = BrassLight),
                onClick = onClick
            ),
        shape = RoundedCornerShape(8.dp),
        color = Color.Transparent,
        border = BorderStroke(1.dp, borderColor)
    ) {
        Box(
            modifier = Modifier
                .background(
                    Brush.verticalGradient(
                        colors = if (isPressed) {
                            listOf(Color(0xFF111111), Color(0xFF1A1B1C))
                        } else {
                            listOf(KeycapTop, KeycapBottom)
                        }
                    )
                )
                .padding(horizontal = 6.dp),
            contentAlignment = Alignment.Center
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                if (icon != null) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = if (isActive) BrassLight else textColor,
                        modifier = Modifier.size(15.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                }
                Text(
                    text = text,
                    color = if (isActive) BrassLight else textColor,
                    fontFamily = if (isArabic) CairoFamily else ChakraPetchFamily,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = if (isArabic) 11.5.sp else 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
fun BrassActionButton(
    text: String,
    icon: ImageVector,
    testTagName: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressed) 0.95f else 1f,
        animationSpec = tween(durationMillis = 100),
        label = "brass_scale"
    )

    Surface(
        modifier = modifier
            .height(48.dp)
            .scale(scale)
            .testTag(testTagName)
            .shadow(elevation = if (isPressed) 1.dp else 5.dp, shape = RoundedCornerShape(10.dp))
            .clip(RoundedCornerShape(10.dp))
            .clickable(
                interactionSource = interactionSource,
                indication = androidx.compose.material3.ripple(color = Color.White),
                onClick = onClick
            ),
        shape = RoundedCornerShape(10.dp),
        color = Color.Transparent,
        border = BorderStroke(1.dp, BrassLight.copy(alpha = 0.7f))
    ) {
        Box(
            modifier = Modifier
                .background(
                    Brush.verticalGradient(
                        colors = if (isPressed) {
                            listOf(BrassDark, BrassMid)
                        } else {
                            listOf(BrassLight, BrassMid, BrassDark)
                        }
                    )
                )
                .padding(horizontal = 6.dp),
            contentAlignment = Alignment.Center
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                Text(
                    text = text,
                    color = BrassTextOnGold,
                    fontFamily = CairoFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.width(5.dp))
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = BrassTextOnGold,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }
}

@Composable
fun GoldOutlineActionButton(
    text: String,
    icon: ImageVector,
    testTagName: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressed) 0.95f else 1f,
        animationSpec = tween(durationMillis = 100),
        label = "outline_scale"
    )

    Surface(
        modifier = modifier
            .height(48.dp)
            .scale(scale)
            .testTag(testTagName)
            .clip(RoundedCornerShape(10.dp))
            .clickable(
                interactionSource = interactionSource,
                indication = androidx.compose.material3.ripple(color = BrassLight),
                onClick = onClick
            ),
        shape = RoundedCornerShape(10.dp),
        color = Color.Transparent,
        border = BorderStroke(1.2.dp, BrassDark)
    ) {
        Box(
            modifier = Modifier
                .background(
                    Brush.verticalGradient(
                        colors = if (isPressed) {
                            listOf(Color(0xFF181612), Color(0xFF100E0C))
                        } else {
                            listOf(Color(0xFF28261F), Color(0xFF1A1916))
                        }
                    )
                )
                .padding(horizontal = 6.dp),
            contentAlignment = Alignment.Center
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                Text(
                    text = text,
                    color = BrassAccentText,
                    fontFamily = CairoFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.width(5.dp))
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = BrassAccentText,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }
}

@Composable
fun PowerSwitchModule(
    isPoweredOn: Boolean,
    onTogglePower: () -> Unit,
    modifier: Modifier = Modifier
) {
    val ledTransition = rememberInfiniteTransition(label = "led_pulse")
    val ledPulseAlpha by ledTransition.animateFloat(
        initialValue = 1f,
        targetValue = 0.65f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1000),
            repeatMode = RepeatMode.Reverse
        ),
        label = "led_alpha"
    )

    val ledColor by animateColorAsState(
        targetValue = if (isPoweredOn) PowerLedGlow else PowerLedDim,
        animationSpec = tween(durationMillis = 200),
        label = "power_led"
    )
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()

    val buttonOffsetY by animateDpAsState(
        targetValue = when {
            isPressed -> 3.dp
            isPoweredOn -> 1.dp
            else -> 0.dp
        },
        animationSpec = tween(durationMillis = 120),
        label = "power_offset_y"
    )

    Row(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(
                Brush.verticalGradient(listOf(Color(0xFF202222), Color(0xFF111313)))
            )
            .border(1.dp, TvGrooveBorder, RoundedCornerShape(12.dp))
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Pulsing LED Indicator (matches @keyframes ledPulse)
        Box(
            modifier = Modifier
                .size(18.dp)
                .alpha(if (isPoweredOn) ledPulseAlpha else 1f),
            contentAlignment = Alignment.Center
        ) {
            if (isPoweredOn) {
                Box(
                    modifier = Modifier
                        .size(18.dp)
                        .background(
                            Brush.radialGradient(
                                colors = listOf(
                                    PowerLedGlow.copy(alpha = 0.85f),
                                    Color.Transparent
                                )
                            ),
                            CircleShape
                        )
                )
            }
            Box(
                modifier = Modifier
                    .size(10.dp)
                    .background(ledColor, CircleShape)
                    .border(0.8.dp, Color.Black.copy(alpha = 0.5f), CircleShape)
            )
        }

        // Mechanical 3D POWER button (matches .power button & .power button.is-on)
        Box(
            modifier = Modifier
                .width(104.dp)
                .height(48.dp)
                .padding(bottom = 3.dp)
                .background(Color(0xFF050505), RoundedCornerShape(8.dp))
        ) {
            Box(
                modifier = Modifier
                    .offset(y = buttonOffsetY)
                    .width(104.dp)
                    .height(45.dp)
                    .testTag("power_button")
                    .clip(RoundedCornerShape(8.dp))
                    .background(
                        Brush.verticalGradient(
                            colors = if (isPoweredOn) {
                                listOf(Color(0xFF262626), Color(0xFF141414), Color(0xFF080808))
                            } else {
                                listOf(Color(0xFF555555), Color(0xFF292929), Color(0xFF111111))
                            }
                        )
                    )
                    .border(
                        width = 1.4.dp,
                        color = if (isPoweredOn) Color(0xFF444444) else Color(0xFF777777),
                        shape = RoundedCornerShape(8.dp)
                    )
                    .clickable(
                        interactionSource = interactionSource,
                        indication = androidx.compose.material3.ripple(color = BrassLight),
                        onClick = onTogglePower
                    ),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "POWER",
                    color = if (isPoweredOn) Color(0xFFFFD97D) else Color(0xFFEEEEEE),
                    fontFamily = ChakraPetchFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp,
                    letterSpacing = 2.sp
                )
            }
        }
    }
}

@Composable
fun BrassVolumeSlider(
    volume: Float,
    onVolumeChange: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Slider(
            value = volume,
            onValueChange = onVolumeChange,
            modifier = Modifier
                .fillMaxWidth()
                .height(30.dp)
                .testTag("volume_slider"),
            colors = SliderDefaults.colors(
                thumbColor = BrassLight,
                activeTrackColor = BrassMid,
                inactiveTrackColor = Color(0xFF3E4044)
            )
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Text(
                text = "MIN",
                color = TextDimLabel,
                fontFamily = ChakraPetchFamily,
                fontSize = 9.sp,
                letterSpacing = 1.sp
            )
            HorizontalDivider(
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 8.dp),
                thickness = 1.dp,
                color = TvGrooveBorder
            )
            Text(
                text = "MAX",
                color = TextDimLabel,
                fontFamily = ChakraPetchFamily,
                fontSize = 9.sp,
                letterSpacing = 1.sp
            )
        }
    }
}

@Composable
fun SpeakerGrilleBar(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(14.dp)
            .clip(RoundedCornerShape(7.dp))
            .background(TvChassisDark)
            .border(1.dp, TvGrooveBorder, RoundedCornerShape(7.dp)),
        contentAlignment = Alignment.Center
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(8.dp)
                .padding(horizontal = 10.dp)
        ) {
            val slotCount = 26
            val step = size.width / slotCount
            for (i in 0..slotCount) {
                val x = i * step
                drawLine(
                    color = Color(0xFF0A0B0C),
                    start = Offset(x, 1f),
                    end = Offset(x, size.height - 1f),
                    strokeWidth = 3f,
                    cap = StrokeCap.Round
                )
            }
        }
    }
}
