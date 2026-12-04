package com.fireamun.iptv.ui.mobile

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.BringIntoViewSpec
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalFoundationApi::class)
class WholePixelBringIntoViewSpecTest {
    /** Compose's TV rule (internal to Compose 1.11): keep the item 30% of the way down the scroll area. */
    private val tvRule = object : BringIntoViewSpec {
        override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
            val target = 0.3f * containerSize
            return offset - if (size <= containerSize && containerSize - target < size) containerSize - size else target
        }
    }

    /** The stall on the TV emulator: a 112 px field at 360 px in a 576 px scroll area. */
    @Test fun aTvFormSettlesOnAWholePixel() {
        // At scroll 187 the field starts at 173 px and the TV rule wants 0.2 px more; at 188 it wants 0.8 px back.
        // A whole-pixel scroll can do neither exactly, so it went back and forth for ever.
        assertEquals(0.2f, tvRule.calculateScrollDistance(173f, 112f, 576f), 0.001f)
        assertEquals(-0.8f, tvRule.calculateScrollDistance(172f, 112f, 576f), 0.001f)
        val form = WholePixelBringIntoViewSpec(tvRule)
        assertEquals(0f, form.calculateScrollDistance(173f, 112f, 576f))
        assertEquals(-1f, form.calculateScrollDistance(172f, 112f, 576f))
    }

    @Test fun otherDistancesAreRoundedToTheNearestPixel() {
        val raw = object : BringIntoViewSpec { override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float) = offset }
        val form = WholePixelBringIntoViewSpec(raw)
        assertEquals(40f, form.calculateScrollDistance(40f, 0f, 0f))
        assertEquals(-20f, form.calculateScrollDistance(-20f, 0f, 0f))
        assertEquals(3f, form.calculateScrollDistance(2.5f, 0f, 0f))
        assertEquals(-2f, form.calculateScrollDistance(-2.4f, 0f, 0f))
        assertEquals(0f, form.calculateScrollDistance(0.49f, 0f, 0f))
    }
}
