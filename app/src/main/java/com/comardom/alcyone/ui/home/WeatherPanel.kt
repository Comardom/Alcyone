package com.comardom.alcyone.ui.home

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import android.os.Looper
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.comardom.alcyone.data.*
import com.comardom.alcyone.ui.CalendarGlass
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import kotlinx.coroutines.*
import kotlin.math.*

internal class WeatherState(context: Context) {
    val prefs = context.getSharedPreferences("weather", Context.MODE_PRIVATE)
    var places by mutableStateOf(runCatching {
        weatherPlaces(prefs.getString("places", "{}")!!)
    }.getOrDefault(emptyList()).ifEmpty { listOf(longting) })
        private set
    var selected by mutableStateOf(places.firstOrNull { it.key == prefs.getString("selected", "") } ?: places.first())
        private set
    var auto by mutableStateOf(prefs.getBoolean("auto", false))
        private set
    var nearby by mutableStateOf<WeatherPlace?>(null)
    var forecast by mutableStateOf<Forecast?>(null)
    var retry by mutableIntStateOf(0)
    var locating by mutableStateOf(false)
    val active get() = if (auto) nearby ?: selected else selected

    fun choose(place: WeatherPlace) {
        enableAuto(false)
        selected = place
        if (places.none { it.key == place.key }) save(places + place)
        prefs.edit().putString("selected", place.key).apply()
        retry++
    }

    fun remove(place: WeatherPlace) {
        if (places.size <= 1) return
        save(places - place)
        if (selected == place) {
            selected = places.first()
            prefs.edit().putString("selected", selected.key).apply()
        }
        prefs.edit().remove("daily:${place.key}").remove("daily:${place.key}_time").apply()
    }

    private fun save(value: List<WeatherPlace>) {
        places = value
        val data = JsonObject().apply { add("results", JsonArray().apply { value.forEach { add(it.json()) } }) }
        prefs.edit().putString("places", data.toString()).apply()
    }

    fun enableAuto(enabled: Boolean) {
        auto = enabled
        if (!enabled) nearby = null
        prefs.edit().putBoolean("auto", enabled).apply()
    }
}

@Suppress("DEPRECATION")
private suspend fun locate(context: Context): WeatherPlace? {
    if (context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) != PackageManager.PERMISSION_GRANTED) return null
    val manager = context.getSystemService(LocationManager::class.java) ?: return null
    val fix = CompletableDeferred<Location>()
    val listener = object : LocationListener {
        override fun onLocationChanged(location: Location) { fix.complete(location) }
        override fun onProviderDisabled(provider: String) = Unit
        override fun onProviderEnabled(provider: String) = Unit
        override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit
    }
    return try {
        val provider = listOf("fused", LocationManager.NETWORK_PROVIDER, LocationManager.PASSIVE_PROVIDER)
            .firstOrNull { it in manager.allProviders && manager.isProviderEnabled(it) } ?: return null
        val cached = manager.getLastKnownLocation(provider)?.takeIf { System.currentTimeMillis() - it.time in 0..600_000L }
        val point = cached ?: run {
            manager.requestLocationUpdates(provider, 0L, 0f, listener, Looper.getMainLooper())
            withTimeoutOrNull(12_000) { fix.await() }
        } ?: return null
        WeatherPlace("当前位置", round(point.latitude * 100) / 100, round(point.longitude * 100) / 100)
    } catch (_: RuntimeException) {
        null
    } finally {
        runCatching { manager.removeUpdates(listener) }
    }
}

@Composable
internal fun WeatherController(state: WeatherState, today: Int, enabled: Boolean) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    if (enabled && state.auto) LaunchedEffect(lifecycle, state.retry) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (isActive) {
                state.locating = true
                try { state.nearby = locate(context) } finally { state.locating = false }
                delay(1_800_000)
            }
        }
    }
    val place = state.active
    if (enabled) LaunchedEffect(lifecycle, place, today, state.retry) {
        state.forecast = null
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (isActive) {
                val result = withContext(Dispatchers.IO) { loadWeather(state.prefs, place, today) }
                state.forecast = result
                delay(if (result.stale) 300_000 else 1_800_000)
            }
        }
    }
}

@Composable
internal fun WeatherRow(glass: CalendarGlass, state: WeatherState, selected: Int) {
    val forecast = state.forecast
    val day = forecast?.days?.get(selected)
    Row(Modifier.scheduleRow(glass).clickable(
        enabled = day == null || (!state.auto && state.places.size > 1),
        onClickLabel = if (day == null) "重试天气" else "切换天气地点",
    ) {
        val places = state.places
        if (day == null) state.retry++
        else state.choose(places[(places.indexOf(state.selected) + 1) % places.size])
    }.padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        if (day != null) WeatherGlyph(day.code, glass.ink)
        Text(state.active.name.substringAfterLast(" · ") + if (forecast?.stale == true && day != null) " · 缓存" else "",
            Modifier.weight(1f), color = glass.mutedInk, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(when {
            forecast == null -> "正在获取天气…"
            day == null -> "天气暂不可用 · 点击重试"
            else -> "${day.label}    ${day.high}° / ${day.low}°"
        }, color = glass.ink, style = MaterialTheme.typography.bodyMedium, maxLines = 1)
    }
}

@Composable
private fun WeatherGlyph(code: Int, ink: Color) {
    Canvas(Modifier.size(24.dp)) {
        val u = size.width / 24f
        fun line(x: Float, y: Float, a: Float, b: Float) =
            drawLine(ink, Offset(x*u,y*u), Offset(a*u,b*u), 1.6f*u, StrokeCap.Round)
        if (code <= 2) {
            val c = if (code == 0) center else Offset(8*u,8*u)
            drawCircle(ink, 4*u, c)
            repeat(8) {
                val angle = it * PI / 4
                val delta = Offset(cos(angle).toFloat(), sin(angle).toFloat()) * u
                drawLine(ink, c + delta*6f, c + delta*8f, 1.6f*u, StrokeCap.Round)
            }
        }
        if (code > 0) {
            drawCircle(ink, 4*u, Offset(6*u,12*u))
            drawCircle(ink, 6*u, Offset(12*u,10*u))
            drawCircle(ink, 4*u, Offset(18*u,12*u))
            when (code) {
                45, 48 -> { line(4f,18f,20f,18f); line(7f,21f,17f,21f) }
                in 71..77, 85, 86 -> repeat(3) { drawCircle(ink, 1.4f*u, Offset((6+6*it)*u,20*u)) }
                in 95..99 -> { line(13f,15f,10f,19f); line(10f,19f,14f,19f); line(14f,19f,11f,23f) }
                in 51..82 -> repeat(3) { val x = 7f + it*6; line(x,18f,x-2f,21f) }
            }
        }
    }
}

@Composable
internal fun WeatherSettings(state: WeatherState) {
    var query by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<WeatherPlace>>(emptyList()) }
    var hint by remember { mutableStateOf("") }
    var searching by remember { mutableStateOf(false) }
    var denied by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val uri = LocalUriHandler.current
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        denied = !it
        state.enableAuto(it)
    }
    SettingSwitch("自动定位", state.auto) {
        if (it) permission.launch(Manifest.permission.ACCESS_COARSE_LOCATION)
        else state.enableAuto(false)
    }
    Text(when {
        denied -> "未获得定位权限，使用手动地点"
        state.auto && state.locating -> "正在定位…"
        state.auto && state.nearby == null -> "定位不可用，暂用${state.selected.name}"
        else -> "开启后仅在前台获取大致位置，将约略经纬度发送给 Open-Meteo 查询天气。"
    }, Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.bodySmall)
    state.places.forEach { place ->
        Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { state.choose(place) }, Modifier.weight(1f)) {
                Text((if (place == state.active) "✓  " else "") + place.name)
            }
            if (state.places.size > 1) TextButton(onClick = { state.remove(place) }) { Text("移除") }
        }
    }
    OutlinedTextField(query, { query = it; results = emptyList(); hint = "" },
        Modifier.padding(horizontal = 16.dp), label = { Text("城市或地区") }, singleLine = true,
        enabled = !searching, trailingIcon = {
            TextButton(enabled = !searching && query.isNotBlank(), onClick = {
                searching = true
                hint = "搜索中…"
                scope.launch {
                    try {
                        results = withContext(Dispatchers.IO) { searchWeatherPlaces(query.trim()) }
                        hint = if (results.isEmpty()) "没有找到，请尝试城市名或拼音" else "点击添加并切换"
                    } catch (cancel: CancellationException) {
                        throw cancel
                    } catch (_: Exception) {
                        hint = "搜索失败，请稍后重试"
                    } finally { searching = false }
                }
            }) { Text("搜索") }
        })
    if (hint.isNotEmpty()) Text(hint, Modifier.padding(16.dp), style = MaterialTheme.typography.bodySmall)
    results.forEach { place ->
        TextButton(onClick = {
            state.choose(place)
            results = emptyList()
            query = ""
            hint = ""
        }) { Text(place.name) }
    }
    TextButton(onClick = { uri.openUri("https://open-meteo.com/") }) { Text("天气数据 · Open-Meteo") }
}
