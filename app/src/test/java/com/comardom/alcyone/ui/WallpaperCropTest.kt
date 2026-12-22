package com.comardom.alcyone.ui

import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import org.junit.Assert.assertEquals
import org.junit.Test

class WallpaperCropTest {
    @Test fun portraitAndLandscapeUseTheSameCentreCropForGlassAndOpening() {
        val square = IntSize(1200, 1200)
        val extent = IntSize(2400, 2400)
        assertEquals(IntOffset(-660, 0) to extent, wallpaperCrop(IntSize(1080, 2400), square))
        assertEquals(IntOffset(0, -660) to extent, wallpaperCrop(IntSize(2400, 1080), square))
    }
}
