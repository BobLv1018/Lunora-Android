package com.lladlam.melox.core.weather

import android.content.Context
import com.lladlam.melox.core.limitedBytes
import android.net.ConnectivityManager
import java.net.Proxy
import java.net.InetSocketAddress
import java.net.ProxySelector
import okhttp3.OkHttpClient
import okhttp3.ConnectionPool
import com.lladlam.melox.ui.settings.MeloXSettingsPreferences
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.Request
import okhttp3.Response

/** Location is chosen explicitly. Never derive it from IP, GPS or the connected music account. */
internal object WeatherRepository {
    const val CITY = "home_weather_city"
    const val ENABLED = "home_weather_shown"
    private const val STORE = "lunora_weather_cache"
    private val gate = Mutex()
    @Volatile private var lastFailure: Pair<String, Long>? = null
    private val client by lazy {
        OkHttpClient.Builder().cookieJar(CookieJar.NO_COOKIES)
            .callTimeout(20, TimeUnit.SECONDS).connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(12, TimeUnit.SECONDS).retryOnConnectionFailure(true).build()
    }

    internal fun weatherProxy(host: String?, port: Int, excluded: Boolean): Proxy? {
        if (excluded || host.isNullOrBlank() || port !in 1..65535) return null
        return Proxy(Proxy.Type.HTTP, InetSocketAddress.createUnresolved(host.trim(), port))
    }

    // Resolve each request against the active Android network. PAC and excluded hosts
    // stay with the platform selector. Never retry a failed proxy via a direct route.
    private suspend fun get(app: Context, url: HttpUrl): String {
        val info = app.getSystemService(ConnectivityManager::class.java)?.defaultProxy
        val host = url.host
        val excluded = info?.exclusionList.orEmpty().any {
            val rule = it.trim()
            rule == "*" || host.equals(rule, true) ||
                (rule.startsWith("*.") && host.endsWith(rule.drop(1), true))
        }
        val proxy = if (info == null || info.pacFileUrl != android.net.Uri.EMPTY) null
            else weatherProxy(info.host, info.port, excluded)
        return weatherClient(proxy).awaitWeather(url)
    }

    internal fun weatherClient(proxy: Proxy?) = client.newBuilder().apply {
            if (proxy != null) proxy(proxy)
            else ProxySelector.getDefault()?.let { proxySelector(it) }
            connectionPool(ConnectionPool(0, 1, TimeUnit.SECONDS))
        }.build()

    private suspend fun OkHttpClient.awaitWeather(url: HttpUrl): String = suspendCancellableCoroutine { continuation ->
        val call = newCall(Request.Builder().url(url).header("Cache-Control", "no-cache").build())
        continuation.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) = continuation.resumeWithException(e)
            override fun onResponse(call: Call, response: Response) {
                try {
                    val json = response.use {
                        if (!it.isSuccessful) throw IOException("天气服务暂不可用")
                        it.body.byteStream().limitedBytes(96 * 1024).toString(Charsets.UTF_8)
                    }
                    continuation.resume(json)
                } catch (e: Exception) {
                    continuation.resumeWithException(e)
                }
            }
        })
    }

    suspend fun cities(context: Context, term: String) = withContext(Dispatchers.IO) {
        val query = term.trim().removeSuffix("市").take(64)
        require(query.length >= 2) { "请输入至少两个字" }
        WeatherCity.results(get(context, HttpUrl.Builder().scheme("https").host("geocoding-api.open-meteo.com")
            .addPathSegments("v1/search").addQueryParameter("name", query)
            .addQueryParameter("count", "8").addQueryParameter("language", "zh")
            .addQueryParameter("format", "json").build()))
    }

    private fun store(context: Context) = context.applicationContext.getSharedPreferences(STORE, Context.MODE_PRIVATE)

    fun cached(context: Context, city: WeatherCity): Conditions? =
        Conditions.restore(store(context).getString("last", "").orEmpty(), city, System.currentTimeMillis())

    @Synchronized
    fun choose(context: Context, city: WeatherCity) {
        if (!selected(context, city)) {
            store(context).edit().remove("last").remove("forecast").remove("forecastStamp").apply()
            lastFailure = null
        }
        MeloXSettingsPreferences.setString(context, CITY, city.encode())
        MeloXSettingsPreferences.setBoolean(context, ENABLED, true)
    }

    @Synchronized
    fun forget(context: Context) {
        MeloXSettingsPreferences.setString(context, CITY, "")
        store(context).edit().remove("last").remove("forecast").remove("forecastStamp").apply()
        lastFailure = null
    }

    private fun selected(app: Context, city: WeatherCity) =
        MeloXSettingsPreferences.boolean(app, ENABLED, true) &&
            WeatherCity.parse(MeloXSettingsPreferences.string(app, CITY))?.coordinates == city.coordinates

    // Keep the user check and commit atomic with respect to changing or clearing a city.
    @Synchronized
    private fun publish(app: Context, city: WeatherCity, current: Conditions): Conditions? {
        if (!selected(app, city)) return null
        store(app).edit().putString("last", current.encode()).apply()
        lastFailure = null
        return current
    }

    fun cachedForecast(context: Context, city: WeatherCity): WeatherForecast? = runCatching {
        val cache = store(context)
        val now = System.currentTimeMillis()
        val stamp = Conditions.restore(cache.getString("forecastStamp", "").orEmpty(), city, now)
            ?: return null
        WeatherForecast.parse(cache.getString("forecast", "").orEmpty(), city, stamp.fetched)
            .takeIf { it.current == stamp && it.sameDay(now) }
            ?.upcoming(now)
    }.getOrNull()

    /** Only requested from the detail page. Serialize with summary refreshes and re-check the city on commit. */
    suspend fun forecast(
        context: Context, city: WeatherCity, manual: Boolean,
        fetch: suspend (HttpUrl) -> String = { get(context, it) },
    ): WeatherForecast? = withContext(Dispatchers.IO) {
        val app = context.applicationContext
        gate.withLock {
            if (!selected(app, city)) return@withLock null
            val previous = cachedForecast(app, city)
            if (!manual && previous?.current?.fresh(System.currentTimeMillis()) == true) return@withLock previous
            val url = endpoint(city)
                .addQueryParameter("current", "temperature_2m,weather_code,is_day,relative_humidity_2m,apparent_temperature,wind_speed_10m,pressure_msl")
                .addQueryParameter("hourly", "temperature_2m,weather_code,is_day,precipitation_probability")
                .addQueryParameter("daily", "weather_code,temperature_2m_min,temperature_2m_max,precipitation_probability_max,sunrise,sunset")
                .addQueryParameter("forecast_days", "7")
                .addQueryParameter("wind_speed_unit", "kmh").build()
            val raw = fetch(url)
            val data = WeatherForecast.parse(raw, city, System.currentTimeMillis())
            currentCoroutineContext().ensureActive()
            synchronized(this@WeatherRepository) {
                if (publish(app, city, data.current) == null) return@synchronized null
                store(app).edit().putString("forecastStamp", data.current.encode()).putString("forecast", raw).apply()
                data
            }
        }
    }

    private fun endpoint(city: WeatherCity) =
        HttpUrl.Builder().scheme("https").host("api.open-meteo.com").addPathSegments("v1/forecast")
            .addQueryParameter("latitude", city.latitude.toString())
            .addQueryParameter("longitude", city.longitude.toString())
            .addQueryParameter("timezone", "auto")

    suspend fun refresh(
        context: Context, city: WeatherCity, manual: Boolean,
        fetch: suspend (HttpUrl) -> String = { get(context, it) },
    ): Conditions? = withContext(Dispatchers.IO) {
        val app = context.applicationContext
        gate.withLock {
            if (!selected(app, city)) return@withLock null
            val previous = cached(app, city)
            val now = System.currentTimeMillis()
            val latestFailure = lastFailure
            if (previous != null && (previous.fresh(now) && !manual || now - previous.fetched < 30_000L)) {
                return@withLock previous
            }
            if (!manual && latestFailure?.first == city.coordinates &&
                now - latestFailure.second in 0 until 60_000L) return@withLock previous
            try {
                val url = endpoint(city).addQueryParameter("current", "temperature_2m,weather_code,is_day").build()
                val current = Conditions.parse(fetch(url), city, System.currentTimeMillis())
                currentCoroutineContext().ensureActive()
                publish(app, city, current)
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                if (!selected(app, city)) return@withLock null
                lastFailure = city.coordinates to System.currentTimeMillis()
                previous?.takeIf { it.visible(System.currentTimeMillis()) }
            }
        }
    }
}
