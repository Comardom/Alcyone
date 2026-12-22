package com.comardom.alcyone.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeContent
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.comardom.alcyone.board.DialSide

@Composable
internal fun DialBar(
    onStart: (DialSide) -> Boolean,
    onTravel: (Double) -> Double,
    onEnd: () -> Unit,
    frosted: Boolean,
    modifier: Modifier = Modifier,
    centerButton: @Composable () -> Unit,
) {
    // Reserve matching margins even with a cutout on just one side. The glass
    // and the interactive disk must share the same physical screen centre.
    val safe = WindowInsets.safeContent.asPaddingValues()
    val direction = LocalLayoutDirection.current
    val inset = maxOf(safe.calculateLeftPadding(direction), safe.calculateRightPadding(direction))
    Row(
        horizontalArrangement = Arrangement.Absolute.Left,
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .fillMaxWidth()
            .glassBar(MaterialTheme.colorScheme.surfaceContainer, frosted)
            .windowInsetsPadding(WindowInsets.safeContent.only(WindowInsetsSides.Bottom))
            .padding(horizontal = inset)
            .height(DialStripHeight + DialProtrusion),
    ) {
        DialFace(DialSide.Left, onStart, onTravel, onEnd, frosted, Modifier.weight(1f).padding(top = DialProtrusion).fillMaxHeight())
        centerButton()
        DialFace(DialSide.Right, onStart, onTravel, onEnd, frosted, Modifier.weight(1f).padding(top = DialProtrusion).fillMaxHeight())
    }
}

@Composable
private fun DialFace(
    side: DialSide,
    onStart: (DialSide) -> Boolean,
    onTravel: (Double) -> Double,
    onEnd: () -> Unit,
    frosted: Boolean,
    modifier: Modifier,
) {
    val colors = MaterialTheme.colorScheme
    var phase by remember { mutableFloatStateOf(0f) }
    var held by remember { mutableStateOf(false) }
    val start by rememberUpdatedState(onStart)
    val travel by rememberUpdatedState(onTravel)
    val end by rememberUpdatedState(onEnd)
    Box(
        modifier = modifier
            .semantics { contentDescription = if (side == DialSide.Left) "左拨轮" else "右拨轮" }
            .pointerInput(side) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    down.consume()
                    if (!start(side)) return@awaitEachGesture
                    held = true
                    try {
                        val factor = (if (side == DialSide.Left) 1.0 else -1.0) / size.width.coerceAtLeast(1)
                        fun move(dx: Float) {
                            // One complete pattern is five grooves. Keep the phase bounded on long drags.
                            val moved = travel(dx * factor) / factor
                            if (moved != 0.0) phase = (phase + moved.toFloat() / 9.dp.toPx()) % 5f
                        }
                        val dragStart = awaitHorizontalTouchSlopOrCancellation(down.id) { change, delta ->
                            change.consume()
                            move(delta)
                        } ?: return@awaitEachGesture
                        horizontalDrag(dragStart.id) { change ->
                            move(change.position.x - change.previousPosition.x)
                            change.consume()
                        }
                    } finally {
                        held = false
                        end()
                    }
                }
            }
            .padding(horizontal = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.fillMaxWidth().height(34.dp).clip(RoundedCornerShape(7.dp))
            .drawWithCache {
                val rim = Brush.verticalGradient(listOf(Color.Black.copy(.16f), Color.Transparent))
                val barrel = Brush.horizontalGradient(
                    0f to Color.Black.copy(.15f), .22f to Color.Transparent,
                     .78f to Color.Transparent,
                    1f to Color.Black.copy(.15f),
                )
                val inset = 1.dp.toPx()
                val pitch = 9.dp.toPx()
                val radius = size.width / 2f
                val limit = (PI * radius / (2 * pitch)).toInt() + 6
                val marker = Path().apply {
                    moveTo(radius - 4.dp.toPx(), inset)
                    lineTo(radius + 4.dp.toPx(), inset)
                    lineTo(radius, 9.dp.toPx())
                    close()
                }
                onDrawBehind {
                    drawRect(rim)
                    val origin = Offset(inset, inset)
                    val face = Size(size.width - 2 * inset, size.height - 2 * inset)
                    drawRect(colors.surfaceContainerHigh.copy(if (frosted) .4f else 1f), origin, face)
                    val turn = phase
                    for (i in -limit..limit) {
                        val angle = (i + turn) * pitch / radius
                        if (angle <= -PI / 2 || angle >= PI / 2) continue
                        val width = cos(angle) * inset
                        val x = radius * (1f + sin(angle))
                        val major = i % 5 == 0
                        val y = if (major) 6.dp.toPx() else 10.dp.toPx()
                        val bottom = size.height - y
                        drawLine(colors.onSurface.copy(if (major) .54f else .27f),
                            Offset(x, y), Offset(x, bottom), width * 1.3f)
                    }
                    drawRect(barrel, origin, face)
                    drawPath(marker, if (held) colors.primary else colors.onSurface)
                }
            })
    }
}

@Composable
internal fun DialButton(
    percent: Int,
    backdrop: BoardBackdropStyle,
    menuOpen: Boolean? = null,
    dismissEditor: Boolean = false,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val pressedTint by animateFloatAsState(if (pressed || menuOpen == true) 1f else 0f,
        tween(90), label = "中键按压反馈")
    val ink = if (backdrop.dark) Color(0xFFE5ECFF) else Color(0xFF34476C)
    Box(Modifier.width(DialDiameter + 8.dp).height(DialStripHeight + DialProtrusion)
        .padding(horizontal = 4.dp, vertical = (DialStripHeight - DialDiameter) / 2)
        .clip(androidx.compose.foundation.shape.CircleShape)
        .drawWithCache {
            val radius = size.minDimension / 2f - 3.dp.toPx()
            val tint = if (backdrop.dark) Color(0xFFB5CFF4) else Color(0xFF385A88)
            val soft = tint.copy(alpha = .48f)
            val clear = tint.copy(alpha = .88f)
            val ring = Brush.sweepGradient(
                0f to soft, .125f to clear, .375f to soft,
                .625f to clear, .875f to soft, 1f to soft,
            )
            // A fine recessed seam around the translucent band.
            val seam = Brush.verticalGradient(
                listOf(Color(0x440E1D35), Color.Transparent, Color(0x66FFFFFF)),
                endY = size.height,
            )
            val hairline = Stroke(.7.dp.toPx())
            val band = Stroke(2.dp.toPx())
            val inset = 1.7.dp.toPx()
            onDrawBehind {
                drawCircle(tint.copy(alpha = .035f + .12f * pressedTint), radius)
                drawCircle(seam, radius + inset, style = hairline)
                drawCircle(ring, radius, alpha = .86f + .14f * pressedTint, style = band)
            }
        }
        .combinedClickable(interactionSource = interaction, indication = null, role = Role.Button,
            onLongClick = if (menuOpen != null) ({ /* Reserved for the hold gesture. */ }) else null,
            onClickLabel = when {
                dismissEditor -> "关闭日程编辑"
                menuOpen == null -> "恢复编辑页原始大小"
                menuOpen -> "收起画板菜单"
                else -> "打开画板菜单"
            },
            onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.size(52.dp), contentAlignment = Alignment.Center) {
            if (menuOpen == true) {
                Canvas(Modifier.size(20.dp)) {
                    val stroke = 2.dp.toPx()
                    drawLine(ink, Offset.Zero, Offset(size.width, size.height), stroke, StrokeCap.Round)
                    drawLine(ink, Offset(size.width, 0f), Offset(0f, size.height), stroke, StrokeCap.Round)
                }
            } else {
                Text("$percent%",
                    color = ink, style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Medium, maxLines = 1,
                    autoSize = androidx.compose.foundation.text.TextAutoSize.StepBased(
                        minFontSize = 9.sp,
                        maxFontSize = 16.sp))
            }
        }
    }
}
