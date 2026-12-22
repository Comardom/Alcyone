package com.comardom.alcyone.data

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.net.URI
import javax.net.ssl.HttpsURLConnection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal fun mergeRemote(base: Timetable, incoming: Timetable): Timetable {
    if (base.lessons.isEmpty() && base.changes.isNullOrEmpty() && base.holidays.isNullOrEmpty()) return incoming
    if (base.start != incoming.start || base.weeks != incoming.weeks || base.periods != incoming.periods)
        throw AnalysisError("学期或节次不同，已保留原课表")
    val merged = base.copy(lessons = (base.lessons + incoming.lessons).distinctBy { it.copy(id = "") })
    if (!merged.valid()) throw AnalysisError("课程时间冲突，已保留原课表")
    return merged
}

internal fun bridgeUrl(input: String): String {
    val uri = URI(input.trim().trimEnd('/'))
    require(uri.scheme == "https" && !uri.host.isNullOrBlank() && uri.rawUserInfo == null &&
        uri.rawQuery == null && uri.rawFragment == null && uri.port in listOf(-1, 443))
    return uri.toASCIIString()
}

private suspend fun AnalysisConfig.call(path: String, body: JsonObject? = null) = withContext(Dispatchers.IO) {
    val connection = URI(bridgeUrl(endpoint) + "/api/v1/" + path).toURL().openConnection() as HttpsURLConnection
    try {
        connection.instanceFollowRedirects = false
        connection.setRequestProperty("X-Alcyone-Version", "3")
        connection.connectTimeout = 8000
        connection.readTimeout = 12000
        connection.setRequestProperty("Authorization", "Bearer " + key)
        if (body != null) {
            connection.doOutput = true
            connection.setRequestProperty("Content-Type", "application/json")
            connection.outputStream.use { it.write(body.toString().encodeToByteArray()) }
        }
        if (connection.responseCode != 200) throw AnalysisError("同步失败 · HTTP ${connection.responseCode}")
        connection.inputStream.bufferedReader().use { JsonParser.parseReader(it).asJsonObject }
    } finally { connection.disconnect() }
}

internal suspend fun syncBridge(config: AnalysisConfig, store: TimetableStore, repository: ScheduleRepository): String? {
    val operation = config.call("next")["operation"]?.takeUnless { it.isJsonNull }?.asJsonObject ?: return null
    val id = operation["id"].asString
    var status = "applied"
    val detail = try {
        executeRemote(id, operation["table"].asJsonObject, store, repository)
    } catch (e: AnalysisError) {
        status = "rejected"
        e.hint.take(200)
    }
    config.call("ack", JsonObject().apply {
        addProperty("id", id)
        addProperty("status", status)
        addProperty("detail", detail)
    })
    if (status == "rejected") return "请求被拒绝 · $detail"
    return when (operation["table"].asJsonObject["tool"]?.asString) {
        "get_timetable" -> "已返回课程表"
        "list_events" -> "已返回日程列表"
        "create_event" -> "已创建日程"
        "create_alarm_series" -> JsonParser.parseString(detail).asJsonObject["message"].asString
        else -> detail
    }
}
