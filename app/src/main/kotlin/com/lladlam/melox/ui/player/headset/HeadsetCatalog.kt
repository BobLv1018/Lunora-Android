package com.lladlam.melox.ui.player.headset

internal enum class HeadsetBrand(val title: String) { Huawei("华为"), Honor("荣耀"), Xiaomi("小米"), Redmi("Redmi"), Poco("POCO") }

internal data class HeadsetModel(
    val brand: HeadsetBrand, val title: String, val variants: String = "", val noiseModes: Int = 0,
) {
    val huawei get() = brand == HeadsetBrand.Huawei || brand == HeadsetBrand.Honor
    val isOpen get() = title.contains(Regex("freeclip|freearc|open|clip|开放|耳夹|骨传导|eyewear", RegexOption.IGNORE_CASE))
}

internal object HeadsetCatalog {
    // Model facts from the supplied Smart Audio 2.0.7.390 device and whitelist records.
    // Variants of the same marketed model share a name. Never guess a hardware id.
    val models = listOf(
        HeadsetModel(HeadsetBrand.Huawei, "HUAWEI FreeBuds 3", "CM-SHK00", 2),
        HeadsetModel(HeadsetBrand.Huawei, "HUAWEI FreeBuds 3i", "WAL-CT025", 0),
        HeadsetModel(HeadsetBrand.Huawei, "HUAWEI FreeLace Pro", "Nile-CN020", 3),
        HeadsetModel(HeadsetBrand.Huawei, "HUAWEI FreeBuds Studio", "M0001", 3),
        HeadsetModel(HeadsetBrand.Huawei, "HUAWEI FreeBuds Pro", "T0003", 3),
        HeadsetModel(HeadsetBrand.Huawei, "HUAWEI FreeBuds 4i", "T0001", 3),
        HeadsetModel(HeadsetBrand.Huawei, "HUAWEI FreeBuds 4", "T0004L", 2),
        HeadsetModel(HeadsetBrand.Huawei, "HUAWEI FreeBuds Lipstick", "T0004K", 2),
        HeadsetModel(HeadsetBrand.Huawei, "HUAWEI FreeBuds SE", "T0010", 0),
        HeadsetModel(HeadsetBrand.Huawei, "HUAWEI FreeLace 活力版", "M0003", 0),
        HeadsetModel(HeadsetBrand.Huawei, "HUAWEI FreeBuds 4E", "T0004L", 2),
        HeadsetModel(HeadsetBrand.Huawei, "HUAWEI FreeBuds Pro 2 +", "T0007", 3),
        HeadsetModel(HeadsetBrand.Huawei, "HUAWEI FreeBuds Pro 2", "T0006", 3),
        HeadsetModel(HeadsetBrand.Huawei, "HUAWEI FreeBuds 5i", "T0012 / T0014", 3),
        HeadsetModel(HeadsetBrand.Huawei, "HUAWEI FreeBuds 5", "T0013", 2),
        HeadsetModel(HeadsetBrand.Huawei, "HUAWEI FreeBuds SE 2", "T0016", 0),
        HeadsetModel(HeadsetBrand.Huawei, "HUAWEI FreeBuds A1", "T0016", 0),
        HeadsetModel(HeadsetBrand.Huawei, "HUAWEI FreeBuds Pro 3", "T0018", 3),
        HeadsetModel(HeadsetBrand.Huawei, "HUAWEI FreeLace Pro 2", "M0004", 3),
        HeadsetModel(HeadsetBrand.Huawei, "HUAWEI FreeClip", "T0017", 0),
        HeadsetModel(HeadsetBrand.Huawei, "HUAWEI FreeBuds Lipstick 2", "T0013", 2),
        HeadsetModel(HeadsetBrand.Huawei, "HUAWEI FreeBuds 6i", "T0019", 3),
        HeadsetModel(HeadsetBrand.Huawei, "HUAWEI FreeBuds 6", "T0020", 2),
        HeadsetModel(HeadsetBrand.Huawei, "HUAWEI FreeBuds Pro 4", "T0022", 3),
        HeadsetModel(HeadsetBrand.Huawei, "HUAWEI FreeBuds SE 3", "T0016", 0),
        HeadsetModel(HeadsetBrand.Huawei, "HUAWEI FreeArc", "T0021", 0),
        HeadsetModel(HeadsetBrand.Huawei, "HUAWEI FreeClip 2", "T0027", 0),
        HeadsetModel(HeadsetBrand.Huawei, "HUAWEI FreeBuds SE 4 ANC", "T0026", 3),
        HeadsetModel(HeadsetBrand.Huawei, "HUAWEI FreeBuds SE 5 MAX", "T0026", 3),
        HeadsetModel(HeadsetBrand.Huawei, "HUAWEI FreeBuds 7i", "T0025", 3),
        HeadsetModel(HeadsetBrand.Huawei, "HUAWEI FreeBuds Pro 5", "T0023", 3),
        HeadsetModel(HeadsetBrand.Huawei, "HUAWEI Eyewear", "Evian-CG010", 0),
        HeadsetModel(HeadsetBrand.Huawei, "HUAWEI Eyewear 2", "Lafite-G00", 0),
        HeadsetModel(HeadsetBrand.Huawei, "HUAWEI FreeBuds 7", "T0028", 3),
        HeadsetModel(HeadsetBrand.Huawei, "HUAWEI FreeBuds Neo", "T0029", 3),
        HeadsetModel(HeadsetBrand.Huawei, "HUAWEI FreeClip 2 典藏版", "T0027K", 0),
        HeadsetModel(HeadsetBrand.Huawei, "EYEWEAR II", "", 0),
        HeadsetModel(HeadsetBrand.Honor, "HONOR Earbuds 2 Lite", "", 3),
        HeadsetModel(HeadsetBrand.Huawei, "HUAWEI FreeBuds 4E 无降噪版", "", 0),
        HeadsetModel(HeadsetBrand.Huawei, "HUAWEI W Buds", "", 3),
        HeadsetModel(HeadsetBrand.Huawei, "HUAWEI W Buds 2", "", 3),
    )
    private fun key(s: String) = s.lowercase().filter { it.isLetterOrDigit() || it == '+' }
        .removePrefix("huawei").removePrefix("华为").removePrefix("le").removePrefix("huawei")
    private val byName = models.associateBy { key(it.title) }
    private val byCode = models.flatMap { m -> m.variants.split(" / ").map { it to m } }
        .groupBy({ key(it.first) }, { it.second }).filter { it.key.length >= 4 && it.value.size == 1 }
    private val xiaomiFamilies = listOf("buds", "earbuds", "earphones", "airdots", "flipbuds", "openwear",
        "openear", "openbuds", "clip", "headphones", "bluetoothheadset", "truewireless", "sportsbluetooth",
        "wirelessear", "originalearbuds", "耳机", "蓝牙耳机", "真无线", "开放式", "耳夹", "骨传导",
        "降噪耳机", "真无线蓝牙", "入耳式", "蓝牙降噪", "双动圈", "无线耳机", "圈铁耳机", "双单元", "运动蓝牙", "真蓝牙", "蓝牙项圈", "头戴式")
    private val vendors = listOf("xiaomi" to HeadsetBrand.Xiaomi, "小米" to HeadsetBrand.Xiaomi,
        "redmi" to HeadsetBrand.Redmi, "红米" to HeadsetBrand.Redmi, "poco" to HeadsetBrand.Poco,
        "mi" to HeadsetBrand.Xiaomi)

    fun identify(name: String): HeadsetModel? {
        val label = name.trim().take(80)
        val id = key(label)
        byName[id]?.let { return it }
        byCode[id]?.singleOrNull()?.let { return it }
        io.github.omegadestroyer.pairfree.protocol.xiaomi.XiaomiModels.fromName(label)?.let {
            val brand = when {
                it.name.startsWith("Redmi", true) -> HeadsetBrand.Redmi
                it.name.startsWith("POCO", true) -> HeadsetBrand.Poco
                else -> HeadsetBrand.Xiaomi
            }
            return HeadsetModel(brand, it.name)
        }
        when (id) {
            "freelacelite" -> return byName["freelace活力版"]
            "freeclip2s" -> return byName["freeclip2典藏版"]
            "freebudsx" -> return byName["freebudsstudio"]
        }
        if (id.startsWith("freebuds") || id.startsWith("freelace") || id.startsWith("freeclip") ||
            id.startsWith("freearc")) return HeadsetModel(HeadsetBrand.Huawei, label)
        val vendor = vendors.firstOrNull { id.startsWith(it.first) }
        val family = if (vendor == null) id else id.removePrefix(vendor.first)
        if (vendor == null && !id.startsWith("flipbuds") && !id.startsWith("airdots")) return null
        if (xiaomiFamilies.none { family.startsWith(it) }) return null
        return HeadsetModel(vendor?.second ?: HeadsetBrand.Xiaomi, label)
    }
}
