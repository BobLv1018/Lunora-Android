package com.lladlam.melox.ui.player

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PhoneLandscapePlayerTest {
    @Test fun widePhoneMovesVolumeBesideSelectorWithoutShrinkingTimeline() {
        val wide = landscapeDeck(324.dp, 428.dp, 336.dp, volume = true, fontScale = 1f)
        assertTrue(wide.volumeBesideSelector)
        assertEquals(122.dp, wide.leftControls)
        assertEquals(200.dp, wide.detailEdge)
        assertEquals(316.dp, wide.fullEdge)
        assertEquals(52.dp, wide.header)
    }

    @Test fun onNarrowWindowsProgressTransportAndVolumeHaveTheirOwnSpace() {
        val narrow = landscapeDeck(240.dp, 320.dp, 270.dp, volume = true, fontScale = 1.4f)
        assertFalse(narrow.volumeBesideSelector)
        assertEquals(164.dp, narrow.leftControls)
        assertEquals(70.dp, narrow.header)
        assertTrue(narrow.detailEdge + narrow.leftControls + 14.dp <= 270.dp)
        assertTrue(narrow.fullEdge <= 240.dp)
        val noVolume = landscapeDeck(240.dp, 320.dp, 270.dp, volume = false, fontScale = 1.4f)
        assertFalse(noVolume.volumeBesideSelector)
        assertEquals(narrow.detailEdge + 42.dp, noVolume.detailEdge)
    }
}
