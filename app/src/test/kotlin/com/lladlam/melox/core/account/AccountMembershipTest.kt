package com.lladlam.melox.core.account

import com.lladlam.melox.core.model.neteaseVipTrack
import com.lladlam.melox.core.model.qqVipTrack
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class AccountMembershipTest {
    private val now = 1_800_000_000_000L
    private fun qq(json: String) = qqAccountMembership(JSONObject(json), "42")
    private fun net(json: String) = neteaseAccountMembership(
        JSONObject().put("code", 200).put("data", JSONObject(json)), "42"
    )

    @Test fun songBadgesIgnorePurchasesDownloadFeesAndViewerStatus() {
        assertTrue(neteaseVipTrack(JSONObject("""{"fee":1}""")))
        assertTrue(neteaseVipTrack(JSONObject("""{"privilege":{"fee":1}}""")))
        for (fee in listOf(0, 4, 8)) assertFalse(neteaseVipTrack(JSONObject().put("fee", fee)))
        assertTrue(qqVipTrack(JSONObject("""{"pay":{"pay_play":1}}""")))
        assertTrue(qqVipTrack(JSONObject("""{"pay":{"payplay":"1"}}""")))
        assertFalse(qqVipTrack(JSONObject("""{"isVip":1,"pay":{"pay_down":1,"pay_play":0}}""")))
    }

    @Test fun qqVipLoginDoesNotDependOnHomepage() {
        assertEquals(true, qq("""{"identity":{"vip":1},"userinfo":{"expire":1800000001}}""")?.visibleAt(now))
        assertEquals(true, qq("""{"svip":"1","identity":{"vip":0}}""")?.active)
        assertEquals(true, qq("""{"identity":{"HugeVip":true}}""")?.active)
        assertEquals(false, qq("""{"identity":{"vip":0},"isVip":1}""")?.active)
    }

    @Test fun qqExpiryAndUnknownAreDistinct() {
        assertEquals(false, qq("""{"identity":{"vip":1},"userinfo":{"expire":1800000000}}""")?.visibleAt(now))
        assertNull(qq("""{"svip":0,"identity":{"level":5,"yearflag":1}}"""))
        assertNull(qq("""{"code":1000,"identity":{"vip":1}}"""))
        assertNull(qq("""{"userinfo":{"uin":"43"},"identity":{"vip":1}}"""))
    }

    @Test fun neteaseHandlesBothExpiryUnitsAndTheExactBoundary() {
        for (value in listOf("1800000001", "1800000001000")) {
            val status = net("""{"userId":42,"associator":{"expireTime":"$value","isSign":false}}""")
            assertEquals(true, status?.visibleAt(now))
            assertEquals(false, status?.visibleAt(now + 1000L))
        }
    }

    @Test fun rejectStaleForeignOrUnconfirmedEntitlements() {
        assertNull(net("""{"redVipLevel":8,"musicPackage":{"expireTime":1900000000000}}"""))
        assertNull(net("""{"userId":43,"vipType":11}"""))
        assertEquals(false, net("""{"isVip":false,"associator":{"expireTime":1900000000000}}""")?.active)
        assertEquals(true, net("""{"vipType":11}""")?.active)
        assertEquals(false, net("""{"vipRights":{"associator":{"expireTime":1799999999}}}""")?.visibleAt(now))
        assertNull(neteaseAccountMembership(JSONObject("""{"code":301,"data":{"vipType":11}}"""), "42"))
    }
}
