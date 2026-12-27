package com.lladlam.melox.core.weather

import org.json.JSONObject
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import kotlin.math.roundToInt

internal data class ForecastHour(
    val time: LocalDateTime, val temperature: Int, val sky: Sky, val daylight: Boolean?, val rain: Int?,
)
internal data class ForecastDay(
    val date: LocalDate, val low: Int, val high: Int, val sky: Sky, val rain: Int?,
    val sunrise: LocalTime?, val sunset: LocalTime?,
)

internal data class WeatherForecast(
    val current: Conditions, val localTime: LocalDateTime, val feels: Int?, val humidity: Int?,
    val wind: Int?, val pressure: Int?, val hours: List<ForecastHour>, val days: List<ForecastDay>,
    private val cityAtFetch: LocalDateTime = localTime,
) {
    // Forecast times are local to the selected city, which can differ from the device by a day.
    fun untilMidnight(now: Long): Long =
        Duration.between(cityAtFetch, localTime.toLocalDate().plusDays(1).atStartOfDay()).toMillis() -
            (now - current.fetched)

    fun sameDay(now: Long) = current.visible(now) && untilMidnight(now) > 0

    fun upcoming(now: Long): WeatherForecast {
        val elapsed = (now - current.fetched).coerceAtLeast(0L)
        return copy(hours = hours.dropWhile { Duration.between(cityAtFetch, it.time).toMillis() <= elapsed })
    }

    companion object {
        fun parse(raw: String, place: WeatherCity, fetched: Long): WeatherForecast {
            val current = Conditions.parse(raw, place, fetched)
            val json = JSONObject(raw)
            val c = json.getJSONObject("current")
            val time = LocalDateTime.parse(c.getString("time"))
            // Observation time may be rounded down to the last quarter hour.
            val clock = json.optInt("utc_offset_seconds", Int.MIN_VALUE)
                .takeIf { it in -64800..64800 }
                ?.let { LocalDateTime.ofInstant(Instant.ofEpochMilli(fetched), ZoneOffset.ofTotalSeconds(it)) }
                ?: time
            require(clock.toLocalDate() == time.toLocalDate())
            val h = json.optJSONObject("hourly")
            val d = json.optJSONObject("daily")
            val date = time.toLocalDate()
            val hours = if (h == null) emptyList() else (0 until h.count(192)).mapNotNull { i ->
                val timestamp = h.time("time", i) ?: return@mapNotNull null
                if (!timestamp.isAfter(time) || timestamp.isAfter(time.plusHours(24))) return@mapNotNull null
                ForecastHour(timestamp, h.number("temperature_2m", i, -100..80) ?: return@mapNotNull null,
                    Sky.at(h.number("weather_code", i, 0..99) ?: -1) ?: return@mapNotNull null,
                    h.number("is_day", i, 0..1)?.let { it == 1 }, h.number("precipitation_probability", i, 0..100))
            }.distinctBy { it.time }.sortedBy { it.time }
            val days = if (d == null) emptyList() else (0 until d.count(8)).mapNotNull { i ->
                val day = runCatching { LocalDate.parse(d.optJSONArray("time")?.optString(i)) }.getOrNull()
                    ?: return@mapNotNull null
                if (day < date || day > date.plusDays(6)) return@mapNotNull null
                val low = d.number("temperature_2m_min", i, -100..80) ?: return@mapNotNull null
                val high = d.number("temperature_2m_max", i, low..80) ?: return@mapNotNull null
                ForecastDay(day, low, high, Sky.at(d.number("weather_code", i, 0..99) ?: -1) ?: return@mapNotNull null,
                    d.number("precipitation_probability_max", i, 0..100),
                    d.time("sunrise", i)?.takeIf { it.toLocalDate() == day }?.toLocalTime(),
                    d.time("sunset", i)?.takeIf { it.toLocalDate() == day }?.toLocalTime())
            }.distinctBy { it.date }.sortedBy { it.date }
            require(days.isNotEmpty() || hours.isNotEmpty())
            return WeatherForecast(current, time, c.number("apparent_temperature", null, -150..120),
                c.number("relative_humidity_2m", null, 0..100), c.number("wind_speed_10m", null, 0..500),
                c.number("pressure_msl", null, 800..1100), hours, days, clock).upcoming(fetched)
        }

        private fun JSONObject.count(limit: Int) = minOf(limit, optJSONArray("time")?.length() ?: 0)
        private fun JSONObject.time(key: String, i: Int) =
            runCatching { LocalDateTime.parse(optJSONArray(key)?.optString(i)) }.getOrNull()
        private fun JSONObject.number(key: String, i: Int?, range: IntRange): Int? {
            val n = if (i == null) optDouble(key) else optJSONArray(key)?.optDouble(i) ?: return null
            return n.takeIf { it.isFinite() && it >= range.first && it <= range.last }?.roundToInt()
        }
    }
}
