package com.lladlam.melox.ui.tv

import com.google.zxing.*
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import com.lladlam.melox.ui.account.createNeteaseQrMatrix
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class TvPlaybackFixesTest {
    @Test fun acceptsFlatAndNestedKeysOnlyForSuccessfulResponses() {
        val payload = JSONObject().put("unikey", "synthetic_42")
        assertEquals("synthetic_42", tvLoginKey(payload))
        assertEquals("synthetic_42", tvLoginKey(JSONObject().put("data", payload)))
        assertNull(tvLoginKey(JSONObject().put("unikey", "a&key=b")))
        assertNull(tvLoginKey(JSONObject().put("unikey", "a".repeat(513))))
        assertNull(tvLoginKey(payload.put("code", 403)))
    }

    @Test fun tvCodeStillScansAfterDownsampling() {
        val text = com.lladlam.melox.ui.account.NeteaseQrBridge.QR_CONTENT_PREFIX + "example".repeat(14)
        val matrix = createNeteaseQrMatrix(text, 768)
        val width = 220
        val pixels = IntArray(width * width) {
            val x = it % width - 15
            val y = it / width - 15
            if (x in 0..189 && y in 0..189 && matrix[x * 768 / 190, y * 768 / 190]) 0xff000000.toInt() else -1
        }
        val bitmap = BinaryBitmap(HybridBinarizer(RGBLuminanceSource(width, width, pixels)))
        assertEquals(text, QRCodeReader().decode(bitmap).text)
    }

    @Test fun scanDoesNotImplyConfirmation() {
        assertEquals(ScanStatus.Waiting, scanStatus(801))
        assertEquals(ScanStatus.Confirm, scanStatus(802))
        assertEquals(ScanStatus.Verify, scanStatus(803))
        assertEquals(ScanStatus.Expired, scanStatus(800))
        assertEquals(ScanStatus.Failed, scanStatus(500))
    }

    @Test fun cascadeSettlesAndMirrorsBothDirections() {
        val up = TvLyricMotion(4, 100f, 500f, 5)
        val down = TvLyricMotion(4, -100f, 500f, 5)
        for (line in 0..8) {
            assertEquals(0f, up.shift(line, 0f), 0f)
            assertEquals(0f, up.shift(line, up.totalMs.toFloat()), 0f)
            for (t in 1..up.totalMs step 17) {
                val delta = up.shift(line, t.toFloat())
                assertTrue(delta.isFinite())
                assertEquals(delta, -down.shift(8 - line, t.toFloat()), .001f)
            }
        }
        assertEquals(1f, up.base(up.totalMs.toFloat()), .001f)
        assertNotEquals(up.shift(4, 80f), up.shift(6, 80f))
    }
}
