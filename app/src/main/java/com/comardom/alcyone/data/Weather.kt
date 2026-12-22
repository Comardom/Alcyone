package com.comardom.alcyone.data

import android.content.SharedPreferences
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.net.URL
import java.net.URLEncoder
import javax.net.ssl.HttpsURLConnection
import kotlin.math.roundToInt

internal data class WeatherPlace(val name: String, val lat: Double, val lon: Double) {
    val key get() = "$lat,$lon"
    fun json() = JsonObject().apply {
        addProperty("name", name)
        addProperty("latitude", lat)
        addProperty("longitude", lon)
    }
}

internal val longting = WeatherPlace("龙亭区", 34.830703, 114.267336)

internal fun weatherPlaces(json: String): List<WeatherPlace> =
    JsonParser.parseString(json).asJsonObject.getAsJsonArray("results")?.map { element ->
        val obj = element.asJsonObject
        val name = listOf("admin1", "admin2", "name").mapNotNull { obj[it]?.asString }
            .distinct().joinToString(" · ")
        WeatherPlace(name, obj["latitude"].asDouble, obj["longitude"].asDouble)
    }.orEmpty().distinctBy { it.key }

internal fun weatherInRange(today: Int, selected: Int) = daysBetween(today, selected) in -3L..7L

internal data class WeatherDay(val code: Int, val high: Int, val low: Int) {
    val label get() = when (code) {
        0 -> "晴"
        1 -> "晴间多云"
        2 -> "多云"
        3 -> "阴"
        45, 48 -> "雾"
        51, 53, 55 -> "毛毛雨"
        56, 57, 66, 67 -> "冻雨"
        61 -> "小雨"
        63 -> "中雨"
        65 -> "大雨"
        71, 73, 75, 77 -> "雪"
        80, 81, 82 -> "阵雨"
        85, 86 -> "阵雪"
        95 -> "雷雨"
        96, 99 -> "雷雨冰雹"
        else -> "未知"
    }
}

internal fun parseForecast(json: String): Map<Int, WeatherDay> {
    val daily = JsonParser.parseString(json).asJsonObject.getAsJsonObject("daily")
    return buildMap {
        daily.getAsJsonArray("time").forEachIndexed { i, day ->
            fun value(name: String) = daily.getAsJsonArray(name).get(i)?.takeUnless { it.isJsonNull }?.asDouble?.roundToInt()
            val code = value("weather_code") ?: return@forEachIndexed
            val max = value("temperature_2m_max") ?: return@forEachIndexed
            val min = value("temperature_2m_min") ?: return@forEachIndexed
            put(day.asString.replace("-", "").toInt(), WeatherDay(code, max, min))
        }
    }
}

private fun getJson(url: String): String {
    val connection = URL(url).openConnection() as HttpsURLConnection
    return try {
        connection.connectTimeout = 8000
        connection.readTimeout = 8000
        connection.inputStream.bufferedReader().use { it.readText() }
    } finally {
        connection.disconnect()
    }
}

private fun findPlaces(name: String) = weatherPlaces(getJson(
    "https://geocoding-api.open-meteo.com/v1/search?name=${URLEncoder.encode(name, "UTF-8")}&count=20&language=zh"
))

internal fun searchWeatherPlaces(name: String): List<WeatherPlace> {
    val matches = findPlaces(name)
    // Two-character searches are exact. Many Chinese cities include 市 in the index.
    if (name.length != 2 || !name.all { it in '一'..'龥' }) return matches
    return (runCatching { findPlaces(name + "市") }.getOrDefault(emptyList()) + matches).distinctBy { it.key }
}

internal data class Forecast(val days: Map<Int, WeatherDay>, val stale: Boolean)

internal fun loadWeather(prefs: SharedPreferences, place: WeatherPlace, today: Int): Forecast {
    val key = if (place.name == "当前位置") "nearby" else "daily:${place.key}"
    val sameLocation = key != "nearby" || prefs.getString("nearby_point", null) == place.key
    val cached = prefs.getString(key, null)?.takeIf { sameLocation }?.let { runCatching { parseForecast(it) }.getOrNull() }.orEmpty()
    val now = System.currentTimeMillis()
    if (now - prefs.getLong(key + "_time", 0) in 0L until 1_800_000L &&
        shiftDay(today, 7) in cached && shiftDay(today, -3) in cached) return Forecast(cached, false)
    return try {
        val raw = getJson("https://api.open-meteo.com/v1/forecast?latitude=${place.lat}&longitude=${place.lon}" +
            "&daily=weather_code,temperature_2m_max,temperature_2m_min&past_days=3&forecast_days=8&timezone=auto")
        val days = parseForecast(raw)
        require(days.isNotEmpty())
        prefs.edit().putString(key, raw).putLong(key + "_time", now).also {
            if (key == "nearby") it.putString("nearby_point", place.key)
        }.apply()
        Forecast(days, false)
    } catch (_: Exception) {
        Forecast(cached, true)
    }
}
