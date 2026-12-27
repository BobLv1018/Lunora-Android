package com.lladlam.melox.core.weather

import org.json.JSONObject
import kotlin.math.roundToInt

internal data class WeatherCity(val name: String, val region: String, val latitude: Double, val longitude: Double) {
    val coordinates get() = "$latitude,$longitude"
    fun encode() = JSONObject().put("name", name).put("region", region)
        .put("latitude", latitude).put("longitude", longitude).toString()

    companion object {
        fun parse(data: String): WeatherCity? = runCatching { parse(JSONObject(data)) }.getOrNull()
        private fun parse(o: JSONObject): WeatherCity? {
            val name = o.optString("name").take(60).trim()
            val lat = o.optDouble("latitude")
            val lon = o.optDouble("longitude")
            if (name.isEmpty() || lat !in -90.0..90.0 || lon !in -180.0..180.0) return null
            val region = o.optString("region").ifEmpty {
                listOf(o.optString("admin1"), o.optString("country")).filter { it.isNotBlank() && it != name }
                    .distinct().joinToString(" · ")
            }
            return WeatherCity(name, region.take(90), lat, lon)
        }

        fun results(data: String): List<WeatherCity> {
            val values = JSONObject(data).optJSONArray("results") ?: return emptyList()
            return (0 until minOf(values.length(), 12)).mapNotNull { values.optJSONObject(it)?.let(::parse) }
                .distinctBy { it.coordinates }
        }
    }
}

internal enum class Sky(val label: String) {
    Clear("晴"), Partly("少云"), Cloud("多云"), Overcast("阴"), Fog("有雾"),
    Drizzle("小雨"), Rain("雨"), Shower("阵雨"), Snow("雪"), Storm("雷雨");

    companion object {
        fun at(code: Int) = when (code) {
            0 -> Clear
            1 -> Partly
            2 -> Cloud
            3 -> Overcast
            45, 48 -> Fog
            51, 53, 55, 56, 57, 61 -> Drizzle
            63, 65, 66, 67 -> Rain
            71, 73, 75, 77, 85, 86 -> Snow
            80, 81, 82 -> Shower
            95, 96, 99 -> Storm
            else -> null
        }
    }
}

internal data class Conditions(
    val city: String, val sky: Sky, val day: Boolean, val celsius: Int, val fetched: Long,
) {
    fun fresh(now: Long) = now - fetched in 0 until REFRESH_MS
    fun visible(now: Long) = now - fetched in 0 until 4 * 60 * 60_000L
    fun encode() = JSONObject().put("city", city).put("sky", sky.name).put("day", day)
        .put("temperature", celsius).put("fetched", fetched).toString()

    companion object {
        const val REFRESH_MS = 30 * 60_000L
        fun parse(data: String, city: WeatherCity, now: Long): Conditions {
            val current = JSONObject(data).getJSONObject("current")
            val temperature = current.getDouble("temperature_2m")
            require(temperature in -100.0..80.0)
            val daylight = current.getInt("is_day")
            require(daylight in 0..1)
            val sky = requireNotNull(Sky.at(current.getInt("weather_code")))
            return Conditions(city.coordinates, sky, daylight == 1, temperature.roundToInt(), now)
        }

        fun restore(data: String, city: WeatherCity, now: Long): Conditions? = runCatching {
            val o = JSONObject(data)
            Conditions(o.getString("city"), Sky.valueOf(o.getString("sky")), o.getBoolean("day"),
                o.getInt("temperature"), o.getLong("fetched")).takeIf {
                    it.city == city.coordinates && it.celsius in -100..80 && it.visible(now)
                }
        }.getOrNull()
    }
}
