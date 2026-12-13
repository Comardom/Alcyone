package com.comardom.alcyone.ui // 声明包名：文件位于 com/comardom/alcyone/ui 目录下

import androidx.compose.foundation.background // Modifier.background：给元素画背景色
import androidx.compose.foundation.layout.Box // Box：单子元素叠放容器，这里用来承载画板内容
import androidx.compose.foundation.layout.BoxScope // BoxScope：Box 内部的作用域类型，content 参数需要它
import androidx.compose.foundation.layout.BoxWithConstraints // BoxWithConstraints：读取父布局实际可用宽高
import androidx.compose.foundation.layout.Column // Column：垂直排列容器，预览占位内容里用到
import androidx.compose.foundation.layout.fillMaxSize // Modifier.fillMaxSize：填满父容器宽高
import androidx.compose.foundation.layout.padding // Modifier.padding：设置内边距
import androidx.compose.foundation.layout.size // Modifier.size：设置固定宽高
import androidx.compose.material3.MaterialTheme // MaterialTheme：读取颜色等主题设计 token
import androidx.compose.material3.Text // Text：文本组件
import androidx.compose.runtime.Composable // @Composable：声明可组合函数
import androidx.compose.ui.Alignment // Alignment：对齐方式
import androidx.compose.ui.Modifier // Modifier：通用修饰符类型
import androidx.compose.ui.graphics.TransformOrigin // TransformOrigin：图形变换的原点
import androidx.compose.ui.layout.Layout // Layout：自定义测量与摆放的底层 API
import androidx.compose.ui.tooling.preview.Preview // @Preview：Android Studio 中直接渲染预览
import androidx.compose.ui.unit.Constraints // Constraints：父布局传给子元素的尺寸约束
import androidx.compose.ui.unit.Dp // Dp：密度无关像素类型
import androidx.compose.ui.unit.constrainHeight // constrainHeight：把高度限制到约束区间内
import androidx.compose.ui.unit.constrainWidth // constrainWidth：把宽度限制到约束区间内
import androidx.compose.ui.unit.dp // dp：创建 Dp 数值
import androidx.compose.ui.unit.sp // sp：创建字号
import kotlin.math.roundToInt // roundToInt：浮点数四舍五入为整数像素

@Composable // 标记为可组合函数，才能在其他 Composable 里调用
fun ScalableBoard( // 可缩放画板：外部决定显示多大，内部先按设计尺寸排版再整体等比缩放
    targetWidth: Dp, // 目标宽度：希望画板在屏幕上占多宽（以后做尺寸控制时只改这个参数）
    modifier: Modifier = Modifier, // 外部附加的修饰符：外边距、对齐等
    designWidth: Dp = 360.dp, // 设计宽度：内部内容以这个宽度为基准排版，默认 360dp
    designHeight: Dp = 240.dp, // 设计高度：设计尺寸的宽高比决定画板比例，默认 3:2
    content: @Composable BoxScope.() -> Unit, // 画板内部内容：在 Box 作用域中书写
) { // 函数体开始
    Layout( // 使用自定义 Layout：先测量内容，再按缩放结果摆放
        modifier = modifier, // 把外部修饰符传给 Layout
        content = { Box(content = content) }, // 把内容包进唯一的 Box，简化测量逻辑
    ) { measurables, constraints -> // 测量阶段：measurables 是可测量的子元素，constraints 是父布局约束
        val designWidthPx = designWidth.roundToPx().coerceAtLeast(1) // 避免父布局没有空间时除以零。
        val designHeightPx = designHeight.roundToPx().coerceAtLeast(1) // 设计高度同样至少用一个像素测量。

        val board = measurables.single().measure( // 唯一子元素按固定设计尺寸测量，保证排版不随容器变化
            Constraints.fixed(designWidthPx, designHeightPx) // fixed：宽高都锁死为设计尺寸
        ) // 测量结束，得到设计尺寸下的排版结果

        val widthScale = targetWidth.toPx() / designWidthPx // 目标宽度对应的缩放比例
        val widthLimitScale = constraints.maxWidth.toFloat() / designWidthPx // 父布局允许的最大宽度对应的缩放上限
        val heightLimitScale = constraints.maxHeight.toFloat() / designHeightPx // 父布局允许的最大高度对应的缩放上限
        val scale = minOf(widthScale, widthLimitScale, heightLimitScale) // 取三者最小值：既能达到目标宽度，又不超出父布局

        val scaledWidth = (designWidthPx * scale).roundToInt() // 缩放后的实际宽度（像素）
        val scaledHeight = (designHeightPx * scale).roundToInt() // 缩放后的实际高度（像素）
        val layoutWidth = constraints.constrainWidth(scaledWidth) // 把宽度限制进父布局给的区间
        val layoutHeight = constraints.constrainHeight(scaledHeight) // 把高度限制进父布局给的区间

        layout(layoutWidth, layoutHeight) { // 宣布本组件最终占用的尺寸
            board.placeWithLayer( // 用图层方式摆放内容，可以对整个内容做统一变换
                x = (layoutWidth - scaledWidth) / 2, // 水平方向居中（父布局比画板宽时留白）
                y = (layoutHeight - scaledHeight) / 2, // 垂直方向居中（父布局比画板高时留白）
            ) { // 图层变换配置开始
                transformOrigin = TransformOrigin(0f, 0f) // 缩放原点设为左上角，避免缩放后位置漂移
                scaleX = scale // 水平方向等比缩放
                scaleY = scale // 垂直方向等比缩放
            } // 图层变换配置结束
        } // 布局结束
    } // 测量与摆放逻辑结束
} // ScalableBoard 函数结束

@Composable // 标记为可组合函数
fun ScalableBoardFillScreen( // 便捷封装：打开软件时，按设备当前可用区域的宽高比铺满屏幕
    modifier: Modifier = Modifier, // 外部附加的修饰符
    scale: Float = 1f, // 只改变显示尺寸，内部仍按整个可用区域排版。
    alignment: Alignment = Alignment.Center, // 缩小时在可用区域中的位置。
    content: @Composable BoxScope.() -> Unit, // 画板内部内容
) { // 函数体开始
    BoxWithConstraints(modifier = modifier.fillMaxSize()) { // 读取父布局实际可用宽高，并让自身铺满
        ScalableBoard( // 调用核心画板，把设备比例作为设计尺寸传进去
            targetWidth = maxWidth * scale, // 从满尺寸计算目标宽度，避免内容重新排版。
            modifier = Modifier.align(alignment), // 在缩放后的占位范围上对齐。
            designWidth = maxWidth, // 设计宽度 = 当前可用宽度
            designHeight = maxHeight, // 设计高度 = 当前可用高度：画板比例 = 设备显示比例
            content = content, // 原样传入内部内容
        ) // ScalableBoard 调用结束
    } // BoxWithConstraints 结束
} // ScalableBoardFillScreen 函数结束

@Composable // 标记为可组合函数
private fun BoardSampleContent() { // 预览用的占位内容：一个标题加一个色块，方便观察缩放效果
    Box( // 外层 Box：铺满整个设计区域
        modifier = Modifier // 修饰符链开始
            .fillMaxSize() // 填满当前设计尺寸
            .background(MaterialTheme.colorScheme.surfaceVariant) // 浅色背景，方便看清画板边界
            .padding(24.dp), // 设计尺寸下的内边距，会随画板一起缩放
        contentAlignment = Alignment.TopStart, // 内容从左上角开始排列
    ) { // Box 内容开始
        Column { // 垂直排列标题和色块
            Text( // 标题文本
                text = "Alcyone", // 显示的文字
                fontSize = 32.sp, // 标题字号（会随画板一起缩放）
                color = MaterialTheme.colorScheme.onSurfaceVariant, // 文字颜色跟随主题
            ) // 标题结束
            Box( // 占位色块，用来检查布局比例
                modifier = Modifier // 修饰符链开始
                    .padding(top = 16.dp) // 与标题保持 16dp 间距
                    .size(72.dp) // 固定 72 × 72 的设计尺寸
                    .background(MaterialTheme.colorScheme.primary), // 用主题主色填充
            ) // 色块结束
        } // Column 结束
    } // 外层 Box 结束
} // BoardSampleContent 结束

@Preview(widthDp = 360, heightDp = 780, showBackground = true, name = "设备比例铺满") // 预览一：模拟手机竖屏打开软件时的比例
@Composable // 预览函数也需要是 Composable
private fun ScalableBoardFillScreenPreview() { // 设备比例预览
    MaterialTheme { // 套一层默认主题，便于使用主题颜色
        ScalableBoardFillScreen { // 按预览窗口的比例铺满画板
            BoardSampleContent() // 使用共用的占位内容
        } // ScalableBoardFillScreen 调用结束
    } // MaterialTheme 结束
} // 设备比例预览结束

@Preview(showBackground = true, name = "固定比例 180dp") // 预览二：固定 3:2 比例、目标宽度 180dp
@Composable // 预览函数也需要是 Composable
private fun ScalableBoardPreviewSmall() { // 小尺寸预览
    MaterialTheme { // 套一层默认主题
        ScalableBoard(targetWidth = 180.dp) { // 传入 180dp 的目标宽度，设计尺寸用默认 360 × 240
            BoardSampleContent() // 使用同一份占位内容
        } // ScalableBoard 调用结束
    } // MaterialTheme 结束
} // 小尺寸预览结束
