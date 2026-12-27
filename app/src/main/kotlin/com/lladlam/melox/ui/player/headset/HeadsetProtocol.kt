package com.lladlam.melox.ui.player.headset

import java.io.DataInputStream
import java.io.IOException

internal enum class Setting(val title: String) {
    Mute("耳机静音"), Noise("噪声控制"), Depth("降噪深度"), Ambient("透传效果"), Eq("耳机音效"),
    Wear("摘下耳机自动暂停"), Latency("低延迟模式"), Quality("蓝牙连接偏好"), Dual("双设备连接"),
    DoubleLeft("左耳 · 轻点两下"), DoubleRight("右耳 · 轻点两下"),
    TripleLeft("左耳 · 轻点三下"), TripleRight("右耳 · 轻点三下"),
    SingleLeft("左耳 · 单击"), SingleRight("右耳 · 单击"),
    HoldLeft("左耳 · 长按"), HoldRight("右耳 · 长按"),
    SlideLeft("左耳 · 滑动"), SlideRight("右耳 · 滑动"),
    AutoNoise("自动降噪"), Spatial("空间音频"), Tracking("头部跟踪"),
    Adaptive("自适应音量"), Surround("虚拟环绕声")
}

internal data class DeviceOption(val current: Int, val choices: Map<Int, String>)
internal data class Battery(val percent: Int, val charging: Boolean = false)
internal data class HeadsetReport(
    val battery: Map<String, Battery> = emptyMap(),
    val firmware: String = "",
    val hardware: String = "",
    val modelCode: String = "",
    val volume: Int? = null,
    val controls: Map<Setting, DeviceOption> = emptyMap(),
    val vendorLink: Boolean = false,
) {
    val detected get() = volume != null || battery.isNotEmpty() || firmware.isNotEmpty() || hardware.isNotEmpty() ||
        modelCode.isNotEmpty() || controls.isNotEmpty()

    fun allows(key: Setting, value: Int): Boolean {
        val option = controls[key] ?: return false
        return value in option.choices && value != option.current
    }
}
internal data class Change(val key: Setting, val value: Int)
internal val toggle = linkedMapOf(0 to "关闭", 1 to "开启")
internal val modes = linkedMapOf(0 to "关闭", 1 to "降噪", 2 to "透传")
internal fun Byte.u() = toInt() and 255
internal fun octets(vararg data: Int) = ByteArray(data.size) { data[it].toByte() }
internal fun ByteArray.word(i: Int) = (this[i].u() shl 8) or this[i+1].u()
internal fun ByteArray?.textValue(): String = this?.takeIf { it.size in 1..64 }
    ?.toString(Charsets.UTF_8)?.trim('\u0000', ' ')?.takeIf { s -> s.all { !it.isISOControl() && it != '\uFFFD' } }.orEmpty()

/** Only named, read-back capabilities enter the UI. There is no arbitrary command path. */
internal interface HeadsetProtocol {
    fun readFrame(input: DataInputStream): ByteArray
    fun initial(): List<ByteArray>
    fun accept(frame: ByteArray): List<ByteArray>
    val report: HeadsetReport
    fun write(change: Change): ByteArray?
    fun verify(change: Change): ByteArray
    fun refresh(): List<ByteArray>
}

internal class HuaweiProtocol(private val model: HeadsetModel) : HeadsetProtocol {
    override var report = HeadsetReport()
        private set

    companion object {
        private fun checksum(data: ByteArray): Int {
            var crc = 0
            for (i in 0 until data.size - 2) {
                crc = crc xor (data[i].u() shl 8)
                repeat(8) {
                    crc = ((crc shl 1) xor if (crc and 0x8000 != 0) 0x1021 else 0) and 0xffff
                }
            }
            return crc
        }

        fun packet(command: Int, vararg values: Pair<Int, ByteArray>): ByteArray {
            val length = 3 + values.sumOf { 2 + it.second.size }
            val data = ByteArray(length + 5)
            octets(90, length shr 8, length, 0, command shr 8, command).copyInto(data)
            var offset = 6
            for ((tag, bytes) in values) {
                data[offset++] = tag.toByte()
                data[offset++] = bytes.size.toByte()
                bytes.copyInto(data, offset)
                offset += bytes.size
            }
            val crc = checksum(data)
            data[offset] = (crc shr 8).toByte()
            data[offset + 1] = crc.toByte()
            return data
        }

        private fun query(cmd: Int, vararg tags: Int) =
            packet(cmd, *tags.map { it to byteArrayOf() }.toTypedArray())
        private val gestures = linkedMapOf(1 to "播放 / 暂停", 2 to "下一首", 7 to "上一首", 0 to "语音助手", 255 to "无操作")
        private val presets = linkedMapOf(1 to "默认", 2 to "低音增强", 3 to "高音增强", 9 to "人声")
    }

    override fun readFrame(input: DataInputStream): ByteArray {
        if (input.readUnsignedByte() != 90) throw IOException("Unexpected headset protocol")
        val length = input.readUnsignedShort()
        if (length !in 3..4096) throw IOException("Invalid length")
        val result = ByteArray(length + 5)
        octets(90, length shr 8, length).copyInto(result)
        input.readFully(result, 3, length + 2)
        return result
    }

    override fun initial() = listOf(query(0x108, 1, 2, 3), query(0x107, 3, 7, 15))
    override fun refresh() = buildList {
        addAll(initial())
        if (!model.isOpen && model.noiseModes > 0) add(query(0x2b2a, 1, 2))
        add(query(0x2b11, 1))
        add(query(0x2b6c, 2))
        add(query(0x2ba3, 1))
        add(query(0x2b2f, 1))
        add(query(0x120, 1, 2))
        add(query(0x126, 1, 2))
        add(query(0x2b4a, 1, 2, 3, 4, 5, 6, 7, 8))
    }

    override fun accept(frame: ByteArray): List<ByteArray> {
        if (frame.size !in 8..4101 || frame[0].u() != 90 || frame.word(1) != frame.size - 5 ||
            frame[3].u() != 0 || frame.word(frame.size-2) != checksum(frame)) return emptyList()
        val fields = mutableMapOf<Int, ByteArray>()
        var i = 6
        while (i < frame.size - 2) {
            if (i+2 > frame.size-2) return emptyList()
            val tag = frame[i++].u()
            val length = frame[i++].u()
            if (i + length > frame.size - 2 || tag in fields) return emptyList()
            fields[tag] = frame.copyOfRange(i, i + length)
            i += length
        }
        fun byte(tag: Int) = fields[tag]?.singleOrNull()?.u()
        val options = report.controls.toMutableMap()
        fun option(key: Setting, current: Int?, choices: Map<Int,String>) {
            if (current != null && current in choices && choices.size > 1) options[key] = DeviceOption(current, choices)
        }
        val cmd = frame.word(4)
        when (cmd) {
            0x0108, 0x0127 -> {
                val levels = mutableMapOf<String, Battery>()
                val parts = fields[2]
                if (parts?.size == 3) {
                    listOf("左耳","右耳","充电盒").forEachIndexed { index, label ->
                        val pct = parts[index].u()
                        if (pct in 1..100) levels[label] = Battery(pct)
                    }
                }
                if (levels.isEmpty()) byte(1)?.takeIf { it in 0..100 }?.let {
                    levels["耳机"] = Battery(it, fields[3]?.any { value -> value.u() == 1 } == true)
                }
                if (levels.isNotEmpty()) report = report.copy(battery = levels)
            }
            0x0107 -> report = report.copy(
                firmware = fields[7].textValue().ifBlank { report.firmware },
                hardware = fields[3].textValue().ifBlank { report.hardware },
                modelCode = fields[15].textValue().ifBlank { report.modelCode },
            )
            0x2b03 -> if (Setting.Noise in options) return listOf(query(0x2b2a, 1, 2))
            0x2b2a -> if (!model.isOpen && fields[1]?.size == 2) {
                val (level, mode) = fields.getValue(1).map { it.u() }
                if (mode !in modes) return emptyList()
                option(Setting.Noise, mode, if (model.noiseModes == 2) modes - 2 else modes)
                options.remove(Setting.Depth)
                options.remove(Setting.Ambient)
                if (model.title.endsWith("Pro 3")) {
                    if (mode == 1) option(Setting.Depth, level, mapOf(0 to "均衡",1 to "舒适",2 to "超强",3 to "动态"))
                    if (mode == 2) option(Setting.Ambient, level, mapOf(2 to "均衡",1 to "人声增强"))
                }
            }
            0x2b11 -> option(Setting.Wear, byte(1), toggle)
            0x2b6c -> option(Setting.Latency, byte(2), toggle)
            0x2ba3 -> option(Setting.Quality, byte(1), mapOf(0 to "连接优先", 1 to "音质优先"))
            0x2b2f -> option(Setting.Dual, byte(1), toggle)
            0x2b4a -> option(Setting.Eq, byte(2), presets.filterKeys { fields[3]?.contains(it.toByte()) == true })
            0x0120, 0x0126 -> {
                val choices = gestures.filterKeys { fields[3]?.contains(it.toByte()) == true }
                option(if (cmd == 0x120) Setting.DoubleLeft else Setting.TripleLeft, byte(1), choices)
                option(if (cmd == 0x120) Setting.DoubleRight else Setting.TripleRight, byte(2), choices)
            }
        }
        if (options != report.controls) report = report.copy(controls = options)
        return emptyList()
    }

    override fun write(change: Change): ByteArray? {
        val (key,v) = change
        if (!report.allows(key,v)) return null
        return when (key) {
            Setting.Noise -> packet(0x2b04, 1 to octets(v, if (v == 0) 0 else 255))
            Setting.Depth -> packet(0x2b04, 1 to octets(1,v))
            Setting.Ambient -> packet(0x2b04, 1 to octets(2,v))
            Setting.Eq -> packet(0x2b49, 1 to octets(v))
            Setting.Wear -> packet(0x2b10, 1 to octets(v))
            Setting.Latency -> packet(0x2b6c, 1 to octets(v))
            Setting.Quality -> packet(0x2ba2, 1 to octets(v))
            Setting.Dual -> packet(0x2b2e, 1 to octets(v))
            Setting.DoubleLeft, Setting.DoubleRight, Setting.TripleLeft, Setting.TripleRight -> {
                val side = if (key == Setting.DoubleLeft || key == Setting.TripleLeft) 1 else 2
                val cmd = if (key == Setting.DoubleLeft || key == Setting.DoubleRight) 0x11f else 0x125
                if (model.title.endsWith("FreeBuds 7")) packet(cmd, 1 to octets(v), 2 to octets(v))
                else packet(cmd, side to octets(v))
            }
            else -> null
        }
    }

    override fun verify(change: Change) = when (change.key) {
        Setting.Noise, Setting.Depth, Setting.Ambient -> query(0x2b2a,1,2)
        Setting.Eq -> query(0x2b4a,1,2,3,4,5,6,7,8)
        Setting.Wear -> query(0x2b11,1)
        Setting.Latency -> query(0x2b6c,2)
        Setting.Quality -> query(0x2ba3,1)
        Setting.Dual -> query(0x2b2f,1)
        Setting.DoubleLeft, Setting.DoubleRight -> query(0x120,1,2)
        Setting.TripleLeft, Setting.TripleRight -> query(0x126,1,2)
        else -> error("Not a Huawei setting")
    }
}

/** Bluetooth SIG VCS 1.0, Volume State and Volume Control Point. */
internal data class VolumeState(val level: Int, val muted: Int, private val counter: Int) {
    fun command(change: Change): ByteArray? {
        if (change.key != Setting.Mute || change.value !in 0..1 || change.value == muted) return null
        return octets(5 + change.value, counter)
    }
    companion object {
        fun parse(bytes: ByteArray) = if (bytes.size == 3 && bytes[1].u() <= 1)
            VolumeState(bytes[0].u(), bytes[1].u(), bytes[2].u()) else null
    }
}
