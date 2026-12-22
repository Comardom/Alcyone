package com.comardom.alcyone.ui

import androidx.compose.ui.geometry.Rect
import org.junit.Assert.assertEquals
import org.junit.Test

class GlassPanesTest {
    private val month = "calendar" to Rect(0f, -100f, 350f, 250.3f)
    private val agenda = "agenda" to Rect(0f, 250f, 350f, 350f)
    private val joined = mapOf("agenda" to "calendar")

    @Test fun linkedPairHasOneOutlineRegardlessOfDrawOrder() {
        val expected = listOf(Rect(0f, -100f, 350f, 350f))
        assertEquals(expected, glassPanes(listOf(month, agenda), joined))
        assertEquals(expected, glassPanes(listOf(agenda, month), joined))
    }

    @Test fun splitCardsKeepSeparateOutlines() {
        assertEquals(listOf(month.second, agenda.second), glassPanes(listOf(month, agenda), emptyMap()))
    }

    @Test fun visibleHalfIsNotLostWhenTheOtherIsCulled() {
        for (part in listOf(month, agenda)) {
            assertEquals(listOf(part.second), glassPanes(listOf(part), joined))
        }
        assertEquals(emptyList<Rect>(), glassPanes(emptyList(), joined))
    }
}
