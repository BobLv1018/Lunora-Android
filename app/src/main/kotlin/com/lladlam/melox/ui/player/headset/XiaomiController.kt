package com.lladlam.melox.ui.player.headset

import io.github.omegadestroyer.pairfree.protocol.*
import io.github.omegadestroyer.pairfree.protocol.Setting as Row
import io.github.omegadestroyer.pairfree.protocol.xiaomi.*
import java.io.IOException
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel

private val switches = mapOf(
    Setting.Dual to "xiaomi_multipoint", Setting.Latency to "xiaomi_low_latency",
    Setting.Wear to "xiaomi_wear_detection", Setting.AutoNoise to "xiaomi_auto_noise",
    Setting.Adaptive to "xiaomi_adaptive_volume", Setting.Spatial to "xiaomi_spatial_audio",
    Setting.Tracking to "xiaomi_head_tracking", Setting.Surround to "xiaomi_virtual_surround"
)
private val choices = mapOf(
    Setting.Depth to "xiaomi_noise_level", Setting.Ambient to "xiaomi_transparency_level",
    Setting.Eq to "xiaomi_sound_effect",
    Setting.SingleLeft to "xiaomi_gesture_single_left", Setting.SingleRight to "xiaomi_gesture_single_right",
    Setting.DoubleLeft to "xiaomi_gesture_double_left", Setting.DoubleRight to "xiaomi_gesture_double_right",
    Setting.TripleLeft to "xiaomi_gesture_triple_left", Setting.TripleRight to "xiaomi_gesture_triple_right",
    Setting.HoldLeft to "xiaomi_gesture_long_left", Setting.HoldRight to "xiaomi_gesture_long_right",
    Setting.SlideLeft to "xiaomi_gesture_slide_left", Setting.SlideRight to "xiaomi_gesture_slide_right"
)
private val gestures = listOf("语音助手","播放 / 暂停","上一首","下一首","音量加","音量减","切换降噪","游戏模式",
    "无操作","拍照","录音","调节音量","AI 字幕","切换歌曲").withIndex().associate { it.index to it.value }
private val effects = mapOf(0 to "均衡", 1 to "人声", 5 to "低音增强", 6 to "高音增强", 7 to "音量增强",
    11 to "经典", 12 to "原声", 13 to "低音减弱", 14 to "哈曼", 15 to "哈曼大师", 16 to "标准", 17 to "户外", 18 to "水下")

// PairFree owns the complete wire session. Expose only options returned by the device.
// Some firmware reports an ANC field even when the product has no ANC hardware.
internal class XiaomiController(val model: XiaomiModel, private val talk: XiaomiSession = XiaomiSession(model)) {
    private val product get() = talk.product?.split(':')?.let {
        val vid = it.firstOrNull()?.toIntOrNull(16)
        val pid = it.getOrNull(1)?.toIntOrNull(16)
        if (vid != null && pid != null) XiaomiProducts.byIds(vid, pid) else null
    } ?: XiaomiProducts.byName(model.name)

    fun snapshot(): HeadsetReport {
        val values = talk.state.values
        fun number(id: Command) = (values[id] as? Value.Number)?.value
        val levels = buildMap {
            for ((key, label) in listOf(Command.BATTERY_LEFT to "左耳", Command.BATTERY_RIGHT to "右耳", Command.BATTERY_CASE to "充电盒"))
                number(key)?.takeIf { it in 0..100 }?.let { put(label, Battery(it)) }
        }
        val functions = product?.funcs.orEmpty()
        val anc = functions.keys.any { it in 1001..1003 || it == 1006 || it == 1007 }
        val controls = buildMap {
            if (anc) number(Command.ANC_MODE)?.takeIf { it in modes }?.let {
                put(Setting.Noise, DeviceOption(it, modes))
            }
            val rows = talk.groups.flatMap { it.settings }.associateBy { it.key }
            for ((key, id) in switches) {
                if (key == Setting.AutoNoise && !anc) continue
                val row = rows[id] as? Row.Toggle ?: continue
                if (row.enabled) put(key, DeviceOption(if (row.on) 1 else 0, toggle))
            }
            for ((key, id) in choices) {
                val row = rows[id] as? Row.Choice ?: continue
                val value = row.value?.toIntOrNull() ?: continue
                val names = when (key) {
                    Setting.Depth -> {
                        // Do not label 20-step hardware with the three-step preset values.
                        if (!anc || functions[1002]?.get("tws_gear").orEmpty().size > 4) continue
                        mapOf(0 to "均衡", 1 to "轻度", 2 to "深度", 4 to "抗风噪")
                    }
                    Setting.Ambient -> if (anc) mapOf(0 to "标准",1 to "人声增强",2 to "环境声增强",3 to "人声增强+") else continue
                    Setting.Eq -> effects
                    else -> gestures
                }
                val available = names.filterKeys { it.toString() in row.options }
                if (value in available && available.size > 1) put(key, DeviceOption(value, available))
            }
        }
        return HeadsetReport(levels, firmware = (values[Command.FIRMWARE_VERSION] as? Value.Text)?.value.orEmpty(),
            modelCode = talk.product.orEmpty(), controls = controls, vendorLink = true)
    }

    private fun change(change: Change): List<ByteArray>? {
        if (talk.authenticated != true || !snapshot().allows(change.key, change.value)) return null
        if (change.key == Setting.Noise) return talk.set(Command.ANC_MODE, change.value)
        switches[change.key]?.let { return talk.change(SettingChange.Toggle(it, change.value == 1)) }
        choices[change.key]?.let { return talk.change(SettingChange.Choice(it, change.value.toString())) }
        return null
    }

    suspend fun run(
        input: Channel<ByteArray>, send: suspend (ByteArray) -> Unit,
        requests: Channel<Change>, publish: (HeadsetReport, String, Boolean) -> Unit
    ) {
        suspend fun receive(): Fed {
            val response = talk.feed(input.receiveCatching().getOrNull() ?: throw IOException("Channel closed"))
            for (bytes in response.now) send(bytes)
            return response
        }
        suspend fun exchange(message: ByteArray, limit: Long): XiaomiFrame? {
            if (!talk.allowed(message)) throw IOException("Unsupported operation")
            send(talk.bytes(message))
            var answer: XiaomiFrame? = null
            withTimeoutOrNull(limit) {
                while (answer == null) {
                    val reply = receive()
                    answer = reply.answers.filterIsInstance<XiaomiFrame>().firstOrNull { talk.answers(message, it) }
                }
            }
            delay(talk.pacing.gapMs)
            return answer?.takeIf { it.status == 0 }
        }
        for (message in talk.start()) {
            exchange(message, if (talk.authenticated == true) 850L else talk.pacing.replyMs)
            if (talk.authenticated != true) throw IOException("No confirmed session")
        }
        if (!snapshot().detected) throw IOException("Empty device response")
        publish(snapshot(), "已连接 · 小米耳机", false)
        var pollAt = System.nanoTime() + 30_000_000_000L
        while (currentCoroutineContext().isActive) {
            val request = requests.tryReceive().getOrNull()
            if (request != null) {
                val writes = change(request)
                val reads = talk.takeReadBacks()
                if (writes.isNullOrEmpty() || reads.isEmpty()) throw IOException("Unsupported setting")
                // Never publish the driver's provisional local state. Require a successful
                // reply for the exact requested item before exposing the new value.
                for (message in writes) exchange(message, 1600)
                delay(120)
                for (read in reads) {
                    val answer = exchange(read, 1900) ?: throw IOException("Readback timed out")
                    if (!confirmed(read, answer)) throw IOException("Missing setting")
                }
                val report = snapshot()
                publish(report, if (report.controls[request.key]?.current == request.value) "已同步" else "耳机未接受更改", true)
            }
            if (System.nanoTime() >= pollAt) {
                for (message in talk.poll()) exchange(message, 900)
                pollAt = System.nanoTime() + 30_000_000_000L
                publish(snapshot(), "已连接 · 小米耳机", false)
            }
            if (withTimeoutOrNull(90L) { receive().changed } == true) publish(snapshot(), "已连接 · 小米耳机", false)
        }
    }

    internal fun confirmed(read: ByteArray, answer: XiaomiFrame): Boolean {
        val sent = XiaomiFrame.parse(read) ?: return false
        if (answer.isCommand || answer.status != 0 || answer.sequence != sent.sequence || answer.opcode != sent.opcode) return false
        if (sent.opcode == XiaomiFrame.GET_RUN_INFO) return XiaomiTargetInfo.parse(answer.body).items[10]?.size == 1
        if (sent.opcode != XiaomiFrame.GET_CONFIG || sent.body.size != 2) return false
        val id = sent.body.word(0)
        return XiaomiItem.parse(answer.body).any { it.id == id && it.value.size >= if (id == 11) 2 else 1 }
    }
}
