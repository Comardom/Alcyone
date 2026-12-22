package com.comardom.alcyone.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Base64
import android.util.Xml
import org.xmlpull.v1.XmlPullParser
import java.io.ByteArrayOutputStream
import java.util.zip.ZipInputStream

private const val SOURCE_LIMIT = 64_000

internal fun timetableImage(context: Context, uri: Uri): String {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
    require(bounds.outWidth > 0 && bounds.outHeight > 0)
    var sample = 1
    while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 2400) sample *= 2
    val bitmap = context.contentResolver.openInputStream(uri)?.use {
        BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
    } ?: error("无法读取图片")
    return try {
        val bytes = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.JPEG, 90, bytes)
        "data:image/jpeg;base64," + Base64.encodeToString(bytes.toByteArray(), Base64.NO_WRAP)
    } finally {
        bitmap.recycle()
    }
}

private fun xml(bytes: ByteArray): XmlPullParser = Xml.newPullParser().apply {
    setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true)
    setInput(bytes.inputStream(), null)
}

private fun sharedStrings(bytes: ByteArray): List<String> {
    val parser = xml(bytes)
    val result = mutableListOf<String>()
    var text = StringBuilder()
    while (parser.next() != XmlPullParser.END_DOCUMENT) {
        if (parser.eventType == XmlPullParser.START_TAG) when (parser.name) {
            "si" -> text = StringBuilder()
            "t" -> text.append(parser.nextText())
        }
        if (parser.eventType == XmlPullParser.END_TAG && parser.name == "si") result.add(text.toString())
    }
    return result
}

private fun sheetText(bytes: ByteArray, strings: List<String>): String {
    val parser = xml(bytes)
    val out = StringBuilder()
    var cell = ""
    var type = ""
    var value = StringBuilder()
    while (parser.next() != XmlPullParser.END_DOCUMENT) {
        if (parser.eventType == XmlPullParser.START_TAG) when (parser.name) {
            "c" -> {
                cell = parser.getAttributeValue(null, "r").orEmpty()
                type = parser.getAttributeValue(null, "t").orEmpty()
                value = StringBuilder()
            }
            "v", "t" -> if (cell.isNotEmpty()) value.append(parser.nextText())
            "mergeCell" -> out.append("合并范围 ").append(parser.getAttributeValue(null, "ref")).append('\n')
        }
        if (parser.eventType == XmlPullParser.END_TAG && parser.name == "c") {
            val content = if (type == "s") value.toString().toIntOrNull()?.let(strings::getOrNull).orEmpty() else value.toString()
            if (content.isNotBlank()) out.append(cell).append('=').append(content.replace('\n', ' ')).append('\t')
            cell = ""
        }
        if (parser.eventType == XmlPullParser.END_TAG && parser.name == "row") out.append('\n')
        require(out.length <= SOURCE_LIMIT) { "表格内容过多，请截取需要的学期。" }
    }
    return out.toString()
}

internal fun timetableFile(context: Context, uri: Uri): String {
    val stream = context.contentResolver.openInputStream(uri)?.buffered() ?: error("无法打开文件")
    return stream.use { input ->
        input.mark(4)
        val zipped = input.read() == 'P'.code && input.read() == 'K'.code
        input.reset()
        if (!zipped) {
            val text = input.reader(Charsets.UTF_8).readTextBounded()
            require(!text.contains('\u0000') && !text.contains('\uFFFD')) { "请使用 XLSX、UTF-8 CSV 或 TSV 文件。" }
            return@use text.trimStart('\uFEFF')
        }
        val files = linkedMapOf<String, ByteArray>()
        var total = 0
        ZipInputStream(input).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                val keep = entry.name in listOf("xl/sharedStrings.xml", "xl/workbook.xml", "xl/_rels/workbook.xml.rels") ||
                    entry.name.matches(Regex("xl/worksheets/[^/]+\\.xml"))
                val bytes = if (keep) ByteArrayOutputStream() else null
                val buffer = ByteArray(8192)
                while (true) {
                    val n = zip.read(buffer)
                    if (n < 0) break
                    total += n
                    require(total <= 8_000_000) { "工作簿过大，请截取课表。" }
                    bytes?.write(buffer, 0, n)
                }
                if (bytes != null) files[entry.name] = bytes.toByteArray()
            }
        }
        val strings = files["xl/sharedStrings.xml"]?.let(::sharedStrings).orEmpty()
        val sheets = files.filterKeys { it.startsWith("xl/worksheets/") }
        require(sheets.isNotEmpty()) { "找不到 XLSX 工作表，请使用 CSV 或截图。" }
        val relationships = mutableMapOf<String, String>()
        files["xl/_rels/workbook.xml.rels"]?.let { bytes ->
            val parser = xml(bytes)
            while (parser.next() != XmlPullParser.END_DOCUMENT) {
                if (parser.eventType == XmlPullParser.START_TAG && parser.name == "Relationship") {
                    val id = parser.getAttributeValue(null, "Id")
                    val target = parser.getAttributeValue(null, "Target").orEmpty()
                    val path = if (target.startsWith("/")) target.removePrefix("/") else "xl/$target"
                    if (path in sheets) relationships[id] = path
                }
            }
        }
        val titles = mutableMapOf<String, String>()
        files["xl/workbook.xml"]?.let { bytes ->
            val parser = xml(bytes)
            while (parser.next() != XmlPullParser.END_DOCUMENT) {
                if (parser.eventType == XmlPullParser.START_TAG && parser.name == "sheet") {
                    val name = parser.getAttributeValue(null, "name").orEmpty()
                    val id = parser.getAttributeValue("http://schemas.openxmlformats.org/officeDocument/2006/relationships", "id")
                    relationships[id]?.let { titles[it] = name }
                }
            }
        }
        buildString {
            sheets.forEach { (name, bytes) ->
                append("工作表：").append(titles[name] ?: name).append('\n')
                    .append(sheetText(bytes, strings)).append('\n')
                require(length <= SOURCE_LIMIT) { "表格内容过多，请截取需要的学期。" }
            }
        }
    }
}

private fun java.io.Reader.readTextBounded(): String = use { reader ->
    val buffer = CharArray(4096)
    buildString {
        while (true) {
            val n = reader.read(buffer)
            if (n < 0) break
            require(length + n <= SOURCE_LIMIT) { "文本过长，请截取课表。" }
            append(buffer, 0, n)
        }
    }
}
