package com.comardom.alcyone.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageShader
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.platform.LocalContext
import android.content.Context
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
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

    fun bitmap(context: Context, blurred: Boolean): ImageBitmap {
        val file = if (blurred) localBlurred else localOriginal
        val bitmap = if (file == null) {
            BitmapFactory.decodeResource(context.resources, if (blurred) blurredImage else image)
        } else context.assets.open("$LOCAL_WALLPAPER_DIR/$file").use { BitmapFactory.decodeStream(it) }
        return requireNotNull(bitmap).apply { prepareToDraw() }.asImageBitmap()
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

internal data class BoardBackdropStyle(
    val dark: Boolean,
    val tint: Color,
    val originalImage: ImageBitmap,
    val blurredImage: ImageBitmap? = null,
) {
    val originalSize = IntSize(originalImage.width, originalImage.height)
}

@Composable
internal fun rememberBoardBackdrop(
    dark: Boolean,
    wallpaper: BoardWallpaper,
    frosted: Boolean,
    tint: Color,
    onReady: () -> Unit,
): BoardBackdropStyle {
    val context = LocalContext.current.applicationContext
    val fallback = remember(context) {
        Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888).apply {
            eraseColor(context.getColor(R.color.startup_background))
        }.asImageBitmap()
    }
    // Keep the last complete pair during wallpaper changes.
    val images by produceState<Pair<ImageBitmap, ImageBitmap?>?>(null, wallpaper, frosted) {
        value = withContext(Dispatchers.IO) {
            try {
                wallpaper.bitmap(context, false) to if (frosted) wallpaper.bitmap(context, true) else null
            } catch (e: java.io.IOException) {
                android.util.Log.w("Backdrop", "Wallpaper unavailable", e)
                fallback to null
            } catch (e: IllegalArgumentException) {
                android.util.Log.w("Backdrop", "Wallpaper decode failed", e)
                fallback to null
            }
        }
    }
    if (images != null) SideEffect(onReady)
    return remember(dark, tint, images) {
        BoardBackdropStyle(dark, tint, images?.first ?: fallback, images?.second)
    }
}

internal fun Modifier.boardBackdrop(style: BoardBackdropStyle): Modifier = drawWithCache {
    val image = style.blurredImage
    val original = style.originalSize
    if (image == null || size.isEmpty()) {
        return@drawWithCache onDrawBehind { drawRect(style.tint) }
    }
    val crop = wallpaperCrop(IntSize(size.width.roundToInt(), size.height.roundToInt()), original)
    val tint = Brush.verticalGradient(listOf(
        style.tint.copy(alpha = if (style.dark) .68f else .58f), style.tint.copy(alpha = .64f),
    ))
    onDrawBehind {
        drawRect(if (style.dark) Color(0xFF11162C) else Color(0xFFEDE1D9))
        drawImage(image, dstOffset = crop.first, dstSize = crop.second)
        drawRect(tint)
        drawRect(AcrylicGrain)
    }
}

// The board already supplies the blurred wallpaper. Tint its live pixels once,
// leaving the moving grid visible through both the strip and the inset disk.
internal fun DrawScope.drawBarTint(solid: Color, frosted: Boolean) {
    drawRect(solid, alpha = if (frosted) .56f else 1f)
    if (frosted) drawRect(AcrylicGrain, alpha = .6f)
}

internal fun wallpaperCrop(frame: IntSize, original: IntSize): Pair<IntOffset, IntSize> {
    val fit = maxOf(frame.width.toFloat() / original.width, frame.height.toFloat() / original.height)
    val size = IntSize((original.width * fit).roundToInt(), (original.height * fit).roundToInt())
    return IntOffset((frame.width - size.width) / 2, (frame.height - size.height) / 2) to size
}

// Undo the pane transform to keep the pre-blurred wallpaper registered to the screen.
// Leave a small contribution from the live board underneath, including other cards.
internal fun DrawScope.drawLiftedBackdrop(style: BoardBackdropStyle, pane: RaisedPane) {
    val rect = pane.bounds
    if (rect.isEmpty) return
    val image = style.blurredImage
    val original = style.originalSize
    if (image == null) {
        drawRect(style.tint, alpha = .64f * pane.lift)
        return
    }
    val (offset, extent) = wallpaperCrop(pane.viewport, original)
    clipRect {
        withTransform({
            scale(size.width / rect.width, size.height / rect.height, Offset.Zero)
            translate(-rect.left, -rect.top)
        }) {
            drawImage(image, dstOffset = offset, dstSize = extent, alpha = .59f * pane.lift)
        }
        drawRect(style.tint, alpha = .40f * pane.lift)
        drawRect(AcrylicGrain, alpha = pane.lift)
        val centre = Offset(
            (pane.viewport.width / 2f - rect.left) * size.width / rect.width,
            (pane.viewport.height / 2f - rect.top) * size.height / rect.height,
        )
        drawRect(Brush.radialGradient(
            listOf(Color.White.copy(.055f), Color.Transparent), centre,
            radius = pane.viewport.width * size.width / rect.width,
        ), alpha = pane.lift)
    }
}

// Sample in window space so the wallpaper stays put while the editor turns or changes hands.
internal fun DrawScope.drawEditorGlass(
    style: BoardBackdropStyle, viewport: IntSize, panelOrigin: Offset, face: Rect, light: Float, editor: Boolean = false,
) {
    if (face.isEmpty || viewport.width <= 0 || viewport.height <= 0) return
    val image = style.blurredImage
    val original = style.originalSize
    clipRect(face.left, face.top, face.right, face.bottom) {
        if (image != null) {
            val (offset, extent) = wallpaperCrop(viewport, original)
            translate(-panelOrigin.x, -panelOrigin.y) {
                drawImage(image, dstOffset = offset, dstSize = extent, alpha = .78f)
            }
        }
        val tint = if (image == null) .88f else if (style.dark) .61f else .54f
        drawRect(style.tint, face.topLeft, face.size, alpha = if (editor) tint + .09f else tint)
        if (image != null) drawRect(AcrylicGrain, face.topLeft, face.size)
        val reflection = Brush.radialGradient(
            listOf(Color.White.copy(alpha = .075f * light), Color.Transparent,
                Color.Black.copy(alpha = .10f * (1f - light))),
            center = Offset(viewport.width / 2f, viewport.height / 2f) - panelOrigin,
            radius = maxOf(viewport.width, viewport.height) * .65f,
        )
        drawRect(reflection, face.topLeft, face.size)
    }
}
