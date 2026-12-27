package io.github.omegadestroyer.pairfree.protocol

// Minimal shared types consumed by the standalone PairFree Xiaomi driver.
enum class Command { BATTERY_LEFT, BATTERY_RIGHT, BATTERY_CASE, FIRMWARE_VERSION, ANC_MODE }
sealed interface Value {
    data class Number(val value: Int): Value
    data class Text(val value: String): Value
}
data class EarbudState(
    val values: Map<Command,Value> = emptyMap(),
    val fit: FitResult? = null,
    val fitTest: Boolean = false,
    val fitSound: Boolean = false
) {
    fun supports(command: Command) = command in values
}
data class FitResult(val left: Fit, val right: Fit) {
    enum class Fit { GOOD, NOT_FIT, UNKNOWN }
}
interface FitTest { fun startFitTest(): List<ByteArray>? }
data class BandEqReport(val preset: String?, val gains: List<Int>?)
interface BandEq {
    val eqBandsHz: List<Int>
    val eqRangeDb: Int
    val eqPresetNames: List<String>
    val eqReport: BandEqReport?
    val eqRestoresOnConnect: Boolean
    val eqConfirmed: Boolean
    fun eqCustomFrames(gains: List<Int>): List<ByteArray>?
    fun eqPresetFrames(name: String): List<ByteArray>?
}
