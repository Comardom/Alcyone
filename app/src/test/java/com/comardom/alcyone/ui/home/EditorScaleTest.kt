package com.comardom.alcyone.ui.home

import org.junit.Assert.assertEquals
import org.junit.Test

class EditorScaleTest {
    @Test fun staysInsideTheReachableRange() {
        assertEquals(0.6, editorScale(1.0, -1.0), 1e-9)
        assertEquals(1.0, editorScale(0.6, 1.0), 1e-9)
    }

    @Test fun outwardThenInwardRestoresTheSheet() {
        val smaller = editorScale(1.0, -0.4)
        assertEquals(smaller, editorScale(editorScale(1.0, -0.25), -0.15), 1e-9)
        assertEquals(1.0, editorScale(smaller, 0.4), 1e-9)
    }

    @Test fun entryDoesNotClampTheBoardScale() {
        for (scale in listOf(.4, .55, .8, 1.0, 1.5, 20.0)) {
            assertEquals(scale, editorScale(scale, 0.0, scale), 1e-9)
        }
        assertEquals(0.8, editorScale(.4, 1.0, .4), 1e-9)
        assertEquals(1.0, editorScale(2.0, -1.0, 2.0), 1e-9)
    }

    @Test fun actionsTrackTheFormAndRemainUsableAtExtremeZoom() {
        for (scale in listOf(.4, .6, .85, 1.0, 1.5)) {
            assertEquals(scale, actionScale(scale, 384.0, 640.0), 1e-9)
        }
        assertEquals(2.0, actionScale(20.0, 384.0, 640.0), 1e-9)
        assertEquals(1.0, actionScale(20.0, 384.0, 200.0), 1e-9)
    }
}
