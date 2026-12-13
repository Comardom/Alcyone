package com.comardom.alcyone.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageShader
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import com.comardom.alcyone.R
import kotlin.math.roundToInt
import kotlin.random.Random

internal const val LOCAL_WALLPAPER_DIR = "local-wallpapers"

internal enum class BoardWallpaper(
    val label: String,
    private val image: Int = 0,
    private val blurredImage: Int = 0,
    private val localOriginal: String? = null,
) {
    Dawn("晨雾", R.drawable.wallpaper_dawn, R.drawable.wallpaper_dawn_blurred),
    Dusk("暮色", R.drawable.wallpaper_dusk, R.drawable.wallpaper_dusk_blurred),
    Feather("Feather（本地）", localOriginal = "feather.jpg"),
    Sunset("Sunset（本地）", localOriginal = "sunset.jpg"),
    LilySilhouette("Lily Silhouette（本地）", localOriginal = "lily_silhouette.jpg"),
    NullState("Null State（本地）", localOriginal = "null_state.png");

    private val localBlurred = localOriginal?.substringBeforeLast('.')?.plus("_blurred.webp")

    fun isAvailable(localFiles: Set<String>): Boolean =
        localOriginal == null || (localOriginal in localFiles && localBlurred in localFiles)

    @Composable
    fun bitmap(blurred: Boolean = false): ImageBitmap {
        val file = if (blurred) localBlurred else localOriginal
        if (file == null) return ImageBitmap.imageResource(if (blurred) blurredImage else image)

        val assets = LocalContext.current.assets
        return remember(assets, file) {
            assets.open("$LOCAL_WALLPAPER_DIR/$file").use {
                BitmapFactory.decodeStream(it).asImageBitmap()
            }
        }
    }
}

internal fun Modifier.acrylicSurface(tint: Color, dark: Boolean): Modifier = drawWithCache {
    // 染色与颗粒覆盖整块画板，模糊背景则由 boardBackdrop 在下层统一绘制。
    val tintBrush = Brush.verticalGradient(
        listOf(tint.copy(alpha = if (dark) 0.68f else 0.58f), tint.copy(alpha = 0.64f)),
    )
    onDrawBehind {
        drawRect(tintBrush)
        drawRect(AcrylicGrain)
    }
}

private val AcrylicGrain by lazy {
    val size = 128
    val random = Random(0)
    val pixels = IntArray(size * size) {
        val alpha = random.nextInt(12)
        val rgb = if (random.nextBoolean()) 0xFFFFFF else 0x000000
        (alpha shl 24) or rgb
    }
    val tile = Bitmap.createBitmap(pixels, size, size, Bitmap.Config.ARGB_8888).asImageBitmap()
    ShaderBrush(ImageShader(tile, TileMode.Repeated, TileMode.Repeated))
}

@Composable
internal fun Modifier.boardBackdrop(
    dark: Boolean,
    wallpaper: BoardWallpaper,
    frosted: Boolean,
    scale: Float,
    alignment: Alignment,
): Modifier {
    val image = wallpaper.bitmap()
    val blurredImage = if (frosted) {
        wallpaper.bitmap(blurred = true)
    } else {
        null
    }
    val base = if (dark) Color(0xFF11162C) else Color(0xFFEDE1D9)

    return drawWithCache {
        val available = IntSize(size.width.roundToInt(), size.height.roundToInt())
        val board = IntSize((available.width * scale).roundToInt(), (available.height * scale).roundToInt())
        val position = alignment.align(board, available, layoutDirection)

        // 原图和预模糊图用同一绘制区域居中裁切，拨轮只改变磨砂的可见范围。
        val fit = maxOf(size.width / image.width, size.height / image.height)
        val imageSize = IntSize((image.width * fit).roundToInt(), (image.height * fit).roundToInt())
        val imageOffset = IntOffset(
            (available.width - imageSize.width) / 2,
            (available.height - imageSize.height) / 2,
        )

        onDrawBehind {
            clipRect {
                drawRect(base)
                drawImage(image, dstOffset = imageOffset, dstSize = imageSize)
                if (blurredImage != null) {
                    clipRect(
                        position.x.toFloat(), position.y.toFloat(),
                        (position.x + board.width).toFloat(), (position.y + board.height).toFloat(),
                    ) {
                        drawImage(blurredImage, dstOffset = imageOffset, dstSize = imageSize)
                    }
                }
            }
        }
    }
}
