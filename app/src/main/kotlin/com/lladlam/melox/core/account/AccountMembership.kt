package com.lladlam.melox.core.account

import org.json.JSONObject

/** Display-only membership. Null means unverified, never a playback permission. */
internal data class AccountMembership(
    val active: Boolean, val expiresAt: Long? = null, val superVip: Boolean = false,
    val superUntil: Long? = null,
) {
    fun visibleAt(now: Long) = active && (expiresAt == null || expiresAt > now)
}

private fun JSONObject.flag(vararg keys: String): Boolean? {
    for (key in keys) {
        when (opt(key)?.toString()?.trim()?.lowercase()) {
            "1", "true" -> return true
            "0", "false" -> return false
        }
    }
    return null
}

private fun JSONObject.expiry(vararg keys: String): Long? {
    for (key in keys) {
        val n = optLong(key, -1L)
        if (n in 1_000_000_000L..9_999_999_999L) return n * 1000L
        if (n in 1_000_000_000_000L..99_999_999_999_999L) return n
    }
    return null
}

internal fun bilibiliMembership(data: JSONObject, owner: String): AccountMembership? {
    if (data.has("isLogin") && !data.optBoolean("isLogin")) return AccountMembership(false)
    val mid = data.optLong("mid")
    if (mid > 0L && mid.toString() != owner) return null
    val vip = data.optJSONObject("vip")
    val active = data.flag("vipStatus", "vip_status") ?: vip?.flag("status", "vipStatus") ?: return null
    val expiry = data.expiry("vipDueDate", "vip_due_date") ?: vip?.expiry("due_date", "vipDueDate")
    val label = vip?.optJSONObject("label") ?: data.optJSONObject("vip_label") ?: data.optJSONObject("vipLabel")
    // Annual membership (vipType 2) alone is not an indication of Super membership.
    val premium = data.flag("isSuperVip", "is_super_vip", "isSvip")
        ?: vip?.flag("is_super_vip", "isSuperVip", "is_svip")
        ?: (label?.optString("text")?.contains("超级大会员") == true ||
            label?.optString("label_theme") in setOf("super_vip", "svip", "super_big_vip"))
    return AccountMembership(active, expiry, superVip = active && premium)
}

internal fun qqProfileMembership(record: JSONObject): Boolean? {
    for (container in listOf("vip", "vipInfo", "vip_info", "vipinfo", "")) {
        val flags = if (container.isEmpty()) record else record.optJSONObject(container) ?: continue
        flags.flag("is_vip", "isvip", "isVip", "isVIP", "isGreenVip", "is_green_vip", "vip")
            ?.let { return it }
    }
    return null
}

internal fun qqAccountMembership(data: JSONObject, owner: String): AccountMembership? {
    if (data.optInt("code", 0) != 0) return null
    val user = data.optJSONObject("userinfo")
    for (block in listOfNotNull(data, user)) {
        val id = block.optString("uin").trim().removePrefix("o").trimStart('0')
        if (id.isNotEmpty() && id.all(Char::isDigit) && id != owner.trimStart('0')) return null
    }
    val identity = data.optJSONObject("identity")
    val vip = identity?.flag("vip", "isVip") ?: qqProfileMembership(data)
    val deluxe = identity?.flag("HugeVip", "huge_vip", "hugeVip")
    val superVip = data.flag("svip", "isSvip", "isSVIP", "is_svip", "isSuperVip")
        ?: identity?.flag("svip", "isSvip", "is_svip", "SuperVip")
        ?: user?.flag("svip", "isSvip")
    // A missing basic flag and svip=0 alone say nothing about ordinary membership.
    if (superVip == true || deluxe == true || vip == true) {
        val end = if (superVip == true) data.expiry("svipEnd", "svip_end")
            else if (deluxe == true) identity?.expiry("HugeVipEnd", "huge_vip_end")
            else user?.expiry("expire", "expireTime") ?: data.expiry("expireTime")
        return AccountMembership(true, end, superVip = superVip == true)
    }
    return vip?.let { AccountMembership(it) }
}

internal fun neteaseAccountMembership(response: JSONObject, owner: String?): AccountMembership? {
    if (response.optInt("code", -1) != 200) return null
    val data = response.optJSONObject("data") ?: return null
    val id = data.optLong("userId", 0L)
    if (id > 0L && owner?.toLongOrNull() != null && owner.toLong() != id) return null
    // Renewal flags, historic levels and a music package are not a current VIP subscription.
    val associator = data.optJSONObject("associator") ?: data.optJSONObject("vipRights")?.optJSONObject("associator")
    val expiry = associator?.expiry("expireTime", "expire_time") ?: data.expiry("vipExpireTime")
    val active = data.flag("isVip", "isVIP", "isBlackVip") ?: associator?.flag("isVip", "valid")
    val plus = data.optJSONObject("redplus") ?: data.optJSONObject("vipRights")?.optJSONObject("redplus")
    val plusExpiry = plus?.expiry("expireTime", "expire_time") ?: data.expiry("svipExpireTime")
    val plusFlag = data.flag("isSvip", "isSVIP", "isSuperVip", "isRedPlus")
        ?: plus?.flag("valid", "isVip", "isValid")
    if (active != false && (plusFlag == true || plusFlag == null && plusExpiry != null)) {
        return AccountMembership(true, expiry ?: plusExpiry, superVip = true, superUntil = plusExpiry)
    }
    if (active != null) return AccountMembership(active, expiry)
    if (expiry != null) return AccountMembership(true, expiry)
    return data.optInt("vipType", -1).takeIf { it >= 0 }?.let { AccountMembership(it > 0) }
}
