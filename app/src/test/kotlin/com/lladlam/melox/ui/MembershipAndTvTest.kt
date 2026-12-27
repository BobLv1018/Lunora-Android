package com.lladlam.melox.ui

import com.lladlam.melox.core.provider.qqmusic.qqHasMembership
import com.lladlam.melox.ui.tv.TvLetters
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class MembershipAndTvTest {
    @Test fun explicitMembership() {
        assertTrue(qqHasMembership(JSONObject("""{"vipInfo":{"isVip":1}}""")))
        assertTrue(qqHasMembership(JSONObject("""{"vip_info":{"is_green_vip":"true"}}""")))
        assertTrue(qqHasMembership(JSONObject("""{"vip":true}""")))
    }
    @Test fun levelAloneIsNotAnEntitlement() {
        assertFalse(qqHasMembership(JSONObject("""{"vip":{"level":8}}""")))
        assertFalse(qqHasMembership(JSONObject("""{"vip":{"isVip":0},"isVip":1}""")))
    }
    @Test fun stableTelevisionIndex() {
        val letters = TvLetters(listOf("#","Z","A","Z","A"))
        assertEquals(listOf("A","Z","#"), letters.options)
        assertEquals(listOf(1,3), letters.positions("Z"))
        assertSame(letters.positions("A"), letters.positions("A"))
        assertNull(letters.positions(null))
        assertNull(letters.positions("X"))
    }
}