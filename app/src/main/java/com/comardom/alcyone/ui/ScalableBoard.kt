package com.comardom.alcyone.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.layout.Layout
import kotlin.math.roundToInt

@Composable
internal fun ScalableWidget(
    scalable: Boolean,
    scale: Float,
    edgeFraction: Float,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    Layout(modifier = modifier, content = { Box { content() } }) { measurables, constraints ->
        // 使用原始可用空间排版；倍率只影响图层，不改变文字换行或其他组件的位置。
        val widget = measurables.single().measure(constraints.copy(minWidth = 0, minHeight = 0))
        val width = maxOf(constraints.minWidth, widget.width)
        val height = maxOf(constraints.minHeight, widget.height)
        val factor = if (scalable) scale else 1f
        val freeX = width - widget.width * factor
        val freeY = height - widget.height * factor
        // 水平始终贴边；日历满尺寸时不占满纵向区域，接近满尺寸时平滑回到居中。
        val docking = ((1f - factor) / 0.3f).coerceIn(0f, 1f)
        val x = (freeX * edgeFraction).roundToInt()
        val y = (freeY * (0.5f + 0.5f * docking)).roundToInt()
        layout(width, height) {
            if (factor == 1f) {
                widget.place(x, y)
            } else {
                widget.placeWithLayer(x, y) {
                    transformOrigin = TransformOrigin(0f, 0f)
                    scaleX = factor
                    scaleY = factor
                }
            }
        }
    }
}
