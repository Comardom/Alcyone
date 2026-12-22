package com.comardom.alcyone.ui.home

import android.Manifest
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.comardom.alcyone.board.BoardComponent
import com.comardom.alcyone.board.ComponentConfiguration
import com.comardom.alcyone.data.*
import com.comardom.alcyone.ui.CalendarGlass

private val colors = listOf(0xff4285db,0xff36a57a,0xffdf6059,0xff9765d1,0xffdd8a32,0xff288eaa,0xffdb6299,0xff818b99).map { Color(it) }
private val weekdays = "一二三四五六日"
private val repeats = listOf("每周", "单周", "双周")
private fun shortDate(date: Int) = "${date / 100 % 100}/${date % 100}"

@Composable
internal fun TimetableCard(component: BoardComponent, store: TimetableStore, today: Int, glass: CalendarGlass,
    configure: () -> Unit, changeTerm: (Int?) -> Unit, changeWeek: (Int?) -> Unit) {
    val config = component.configuration as ComponentConfiguration.Timetable
    val table = store.selected(config.termStart, today)
    var pickingTerm by remember { mutableStateOf(false) }
    if (pickingTerm) GlassDialog(onDismissRequest = { pickingTerm = false },
        title = { Text("切换学期") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                TextButton({ changeTerm(null); pickingTerm = false }, Modifier.fillMaxWidth()) {
                    Text(if (config.termStart == null) "✓ 自动跟随今天" else "自动跟随今天")
                }
                for (term in store.terms) {
                    TextButton({ changeTerm(term.start); pickingTerm = false }, Modifier.fillMaxWidth()) {
                        val mark = if (term.start == config.termStart) "✓ " else ""
                        Text("$mark${term.start / 10000}年${shortDate(term.start)} – ${shortDate(term.date(term.weeks, 7))} · ${term.weeks}周")
                    }
                }
            }
        }, confirmButton = { TextButton({ pickingTerm = false }) { Text("关闭") } })
    val current = table.week(today)
    val week = (config.week ?: current).coerceIn(1, table.weeks)
    val days = table.visibleDays(week, config.hideEmpty)
    val start = shiftDay(table.start, (week - 1) * 7)
    var draft by remember(table) { mutableStateOf<Lesson?>(null) }
    var occurrence by remember(table) { mutableStateOf<ActualLesson?>(null) }
    var extra by remember(table) { mutableStateOf<CourseChange?>(null) }
    var addDate by remember(table) { mutableStateOf<Int?>(null) }
    var importing by remember { mutableStateOf(false) }
    var activitySession by remember(table) { mutableStateOf<CourseSession?>(null) }
    val context = LocalContext.current
    val activities = remember { CourseActivityStore(context.applicationContext) }
    var revision by remember { mutableIntStateOf(0) }
    DisposableEffect(activities) {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key?.startsWith("activity:") == true) revision++
        }
        activities.prefs.registerOnSharedPreferenceChangeListener(listener)
        onDispose { activities.prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    val sessions = remember(table, week) {
        (1..7).associateWith { table.sessions(table.date(week, it)) }
    }
    val entries = remember(sessions, revision) {
        sessions.values.flatten().associate { it.key to activities.entry(it.key) }
    }
    fun newLesson(day: Int, first: Int) {
        addDate = table.date(week, day)
        draft = table.draft(day, first, week)
    }
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.scheduleRow(glass), verticalAlignment = Alignment.CenterVertically) {
            HeaderAction("‹", glass, week > 1) { changeWeek(week - 1) }
            Column(Modifier.weight(1f).fillMaxHeight().clickable { if (store.terms.size > 1) pickingTerm = true else changeWeek(null) },
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                Text("${component.title} · 第${week}周", color = glass.ink, fontWeight = FontWeight.Bold,
                    fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val range = "${shortDate(start)} – ${shortDate(shiftDay(start, 6))}"
                val status = when {
                    store.terms.size > 1 -> "切换学期"
                    config.week != null -> "回本周"
                    current < 1 -> "未开学"
                    current > table.weeks -> "已结课"
                    else -> if (week % 2 == 1) "单周" else "双周"
                }
                Text("$range · $status", color = glass.mutedInk, fontSize = 11.sp, lineHeight = 13.sp)
            }
            HeaderAction("›", glass, week < table.weeks) { changeWeek(week + 1) }
            HeaderAction("AI", glass) { importing = true }
            HeaderAction("＋", glass) { newLesson(days.first(), 1) }
        }
        Row(Modifier.scheduleRow(glass)) {
            Box(Modifier.fillMaxHeight().fillMaxWidth(.13f).clickable(onClick = configure), contentAlignment = Alignment.Center) {
                Text("设置", color = glass.ink, fontSize = 12.sp)
            }
            for (day in days) {
                val date = shiftDay(start, day - 1)
                Column(Modifier.weight(1f).fillMaxHeight().background(if (date == today) colors[0].copy(.26f) else Color.Transparent)
                    .clickable { newLesson(day, 1) }, horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center) {
                    Text("周${weekdays[day - 1]}", color = glass.ink, fontSize = 12.sp, lineHeight = 16.sp)
                    Text(shortDate(date), color = glass.mutedInk, fontSize = 10.sp, lineHeight = 13.sp)
                    table.holiday(date).firstOrNull()?.let {
                        Text(it.name, color = glass.ink, fontSize = 9.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
        Row(Modifier.scheduleRow(glass, table.rows - 2)) {
            Column(Modifier.fillMaxHeight().fillMaxWidth(.13f)) {
                table.periods.forEachIndexed { index, period ->
                    Column(Modifier.weight(1f).fillMaxWidth().border(.4.dp, glass.divider).clickable(onClick = configure),
                        verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("${index + 1}", color = glass.ink, fontSize = 12.sp, lineHeight = 14.sp)
                        Text(clockText(period.start), color = glass.mutedInk, fontSize = 10.sp, lineHeight = 12.sp)
                    }
                }
            }
            for (day in days) {
                val courses = table.actual(week, day).associateBy { it.lesson.first }
                Column(Modifier.weight(1f).fillMaxHeight()) {
                    var period = 1
                    while (period <= table.periods.size) {
                        val first = period
                        val actual = courses[first]
                        val lesson = actual?.lesson
                        val count = (lesson?.last ?: first) - first + 1
                        val tint = lesson?.let { colors[it.color] }
                        Box(Modifier.weight(count.toFloat()).fillMaxWidth()
                            .background(tint?.copy(.32f) ?: Color.Transparent)
                            .border(if (lesson == null) .35.dp else .8.dp, tint?.copy(.7f) ?: glass.divider)
                            .clickable { if (lesson == null) newLesson(day, first) else occurrence = actual },
                            contentAlignment = Alignment.Center) {
                            if (lesson != null) {
                                val session = sessions[day].orEmpty().find { actual in it.lessons }
                                val entry = session?.let { entries[it.key] }
                                val behavior = entry?.actual?.takeIf { it.isNotBlank() }?.let { "✓ $it" }
                                    ?: entry?.plan?.takeIf { it.isNotBlank() }?.let { "计划 $it" }
                                Text(listOf((if (actual.change != null) "＊" else "") + lesson.name, lesson.room, lesson.teacher, behavior.orEmpty()).filter { it.isNotBlank() }.joinToString("\n"),
                                    Modifier.padding(horizontal = 2.dp), color = glass.ink, fontSize = 11.sp,
                                    lineHeight = 14.sp, textAlign = TextAlign.Center, overflow = TextOverflow.Ellipsis,
                                    maxLines = count * 2)
                            }
                        }
                        period += count
                    }
                }
            }
        }
    }
    if (importing) TimetableImportDialog(store, table) { importing = false }
    activitySession?.let { session ->
        CourseActivityEditor(session, activities, { activitySession = null })
    }
    draft?.let { lesson ->
        val date = addDate
        if (date != null) GlassDialog(onDismissRequest = { draft = null; addDate = null },
            title = { Text("添加课程 · ${shortDate(date)}") },
            text = { Column {
                TextButton({ importing = true; draft = null; addDate = null }, Modifier.fillMaxWidth()) { Text("AI 批量导入课程表") }
                TextButton({ addDate = null }, Modifier.fillMaxWidth()) { Text("添加固定课程") }
                TextButton({
                    extra = CourseChange(date = date, lesson = lesson)
                    draft = null
                    addDate = null
                }, Modifier.fillMaxWidth()) { Text("仅这一天临时加课") }
            } }, confirmButton = { TextButton({ draft = null; addDate = null }) { Text("取消") } })
        else LessonEditor(table, lesson, { store.save(it); draft = null }, { draft = null })
    }
    occurrence?.let { actual ->
        GlassDialog(onDismissRequest = { occurrence = null }, title = { Text(actual.lesson.name) },
            text = { Column {
                Text("${shortDate(actual.date)} · 第 ${actual.lesson.first}–${actual.lesson.last} 节")
                val session = table.sessions(actual.date).find { actual in it.lessons }
                if (session != null) TextButton({
                    activitySession = session
                    occurrence = null
                }, Modifier.fillMaxWidth()) { Text("课前计划与课后回执") }
                TextButton({
                    extra = actual.change ?: CourseChange(sourceId = actual.lesson.id, sourceDate = actual.date,
                        date = actual.date, lesson = actual.lesson)
                    occurrence = null
                }, Modifier.fillMaxWidth()) { Text("仅调整这次课") }
                if (actual.change == null) TextButton({
                    draft = actual.lesson
                    occurrence = null
                }, Modifier.fillMaxWidth()) { Text("编辑固定课程") }
            } },
            confirmButton = { TextButton({
                val changed = actual.change
                val next = when {
                    changed?.sourceId == null && changed != null -> table.copy(changes = table.changes.orEmpty().filterNot { it.id == changed.id })
                    changed != null -> table.withChange(changed.copy(date = changed.sourceDate ?: actual.date, lesson = null))
                    else -> table.withChange(CourseChange(sourceId = actual.lesson.id, sourceDate = actual.date, date = actual.date))
                }
                store.save(next)
                occurrence = null
            }) { Text(if (actual.change?.sourceId == null && actual.change != null) "删除临时加课" else "停这一次课") } },
            dismissButton = { TextButton({ occurrence = null }) { Text("取消") } })
    }
    extra?.let { change ->
        DatedLessonEditor(table, change, { store.save(it); extra = null }, { extra = null })
    }
}

@Composable
private fun HeaderAction(label: String, glass: CalendarGlass, enabled: Boolean = true, click: () -> Unit) {
    Box(Modifier.fillMaxHeight().aspectRatio(1f).clickable(enabled = enabled, onClick = click), contentAlignment = Alignment.Center) {
        Text(label, color = if (enabled) glass.ink else glass.mutedInk.copy(alpha = .35f), fontSize = if (label == "AI") 15.sp else 23.sp)
    }
}

@Composable
private fun CoursePanel(title: String, dismiss: () -> Unit, error: String?, save: () -> Unit,
    content: @Composable ColumnScope.() -> Unit) {
    GlassDialog(onDismissRequest = dismiss, title = { Text(title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                content()
                if (error != null) Text(error, color = MaterialTheme.colorScheme.error)
            }
        },
        confirmButton = { TextButton(save, enabled = error == null) { Text("保存") } },
        dismissButton = { TextButton(dismiss) { Text("取消") } },
    )
}

@Composable
private fun Step(label: String, number: Int, range: IntRange, change: (Int) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f))
        TextButton({ change(number - 1) }, enabled = number > range.first) { Text("−") }
        Text(number.toString())
        TextButton({ change(number + 1) }, enabled = number < range.last) { Text("＋") }
    }
}

@Composable
private fun LessonEditor(table: Timetable, original: Lesson, save: (Timetable) -> Unit, dismiss: () -> Unit) {
    var item by remember { mutableStateOf(original) }
    val existing = table.lessons.any { it.id == original.id }
    val others = table.lessons.filterNot { it.id == original.id }
    val clash = others.firstOrNull(item::overlaps)
    val error = when {
        item.name.isBlank() -> "请输入课程名称"
        (item.from..item.until).none(item::occurs) -> "所选周次不包含${repeats[item.parity]}"
        clash != null -> "与「${clash.name}」时间重叠，请调整节次或周次"
        !table.copy(lessons = others + item).changesValid() -> "与已有临时调课、停课或加课冲突，请先在设置中处理这些变动"
        else -> null
    }
    var deleting by remember { mutableStateOf(false) }
    CoursePanel(if (existing) "编辑课程" else "添加课程", dismiss, error, {
        save(table.copy(lessons = others + item.copy(name = item.name.trim())))
    }) {
        OutlinedTextField(item.name, { item = item.copy(name = it) }, Modifier.fillMaxWidth(), label = { Text("课程名称") }, singleLine = true)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(item.room, { item = item.copy(room = it) }, Modifier.weight(1f), label = { Text("教室") }, singleLine = true)
            OutlinedTextField(item.teacher, { item = item.copy(teacher = it) }, Modifier.weight(1f), label = { Text("教师") }, singleLine = true)
        }
        Text("星期${weekdays[item.day - 1]} · ${repeats[item.parity]} · 第${item.from}–${item.until}周", style = MaterialTheme.typography.labelLarge)
        Row {
            weekdays.forEachIndexed { index, day ->
                TextButton({ item = item.copy(day = index + 1) }, Modifier.weight(1f), contentPadding = PaddingValues(0.dp)) {
                    Text(day.toString(), color = if (item.day == index + 1) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                        fontWeight = if (item.day == index + 1) FontWeight.Bold else FontWeight.Normal)
                }
            }
        }
        Step("开始节次", item.first, 1..table.periods.size) { item = item.copy(first = it, last = maxOf(it, item.last)) }
        Step("结束节次", item.last, item.first..table.periods.size) { item = item.copy(last = it) }
        Text("${clockText(table.periods[item.first-1].start)} – ${clockText(table.periods[item.last-1].end)}")
        Step("开始周", item.from, 1..table.weeks) { item = item.copy(from = it, until = maxOf(it, item.until)) }
        Step("结束周", item.until, item.from..table.weeks) { item = item.copy(until = it) }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            repeats.forEachIndexed { i, name -> FilterChip(item.parity == i, { item = item.copy(parity = i) }, { Text(name) }) }
        }
        Row {
            colors.forEachIndexed { i, tint ->
                Box(Modifier.weight(1f).aspectRatio(1f).clickable { item = item.copy(color = i) }
                    .padding(4.dp).background(tint, CircleShape), contentAlignment = Alignment.Center) {
                    if (item.color == i) Text("✓", color = Color.White)
                }
            }
        }
        if (existing) TextButton({
            if (deleting) save(table.copy(lessons = others, changes = table.changes.orEmpty().filterNot { it.sourceId == original.id })) else deleting = true
        }) { Text(if (deleting) "再次点击，删除该课程及其临时变动" else "删除课程", color = MaterialTheme.colorScheme.error) }
    }
}

@Composable
internal fun TimetableSettings(component: BoardComponent, store: TimetableStore,
    save: (BoardComponent) -> Unit, dismiss: () -> Unit) {
    val config = component.configuration as ComponentConfiguration.Timetable
    val context = LocalContext.current
    val activityStore = remember { CourseActivityStore(context.applicationContext) }
    var receipts by remember { mutableStateOf(activityStore.enabled) }
    var permissionGranted by remember { mutableStateOf(Build.VERSION.SDK_INT < 33 ||
        context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        permissionGranted = it
        if (it) { receipts = true; activityStore.enable(true) }
    }
    var hide by remember { mutableStateOf(config.hideEmpty) }
    var title by remember { mutableStateOf(component.title) }
    var clearing by remember { mutableStateOf(false) }
    val baseline = remember { store.selected(config.termStart) }
    if (clearing) GlassDialog(
        onDismissRequest = { clearing = false },
        title = { Text("清空 ${baseline.start} 学期课表？") },
        text = { Text("将清除固定课程、临时变动和校历假期，保留学期、节次设置和独立日程。未保存的设置将丢弃。") },
        confirmButton = { TextButton({
            store.save(baseline.cleared())
            dismiss()
        }, enabled = store.selected(config.termStart) == baseline) { Text("确认清空", color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton({ clearing = false }) { Text("取消") } },
    )
    var table by remember { mutableStateOf(baseline) }
    val periods = table.periods
    var holidayDraft by remember { mutableStateOf<SchoolHoliday?>(null) }
    var holidayIndex by remember { mutableIntStateOf(-1) }
    val error = when {
        store.selected(config.termStart) != baseline -> "课程表已同步，请重新打开设置"
        store.terms.overlapsTerm(table, baseline.start) -> "学期日期与其他学期重叠"
        title.isBlank() -> "请填写组件名称"
        !table.valid() -> "请检查节次、学期范围以及已设定的课程和临时变动"
        else -> null
    }
    CoursePanel("课程表设置", dismiss, error, {
        store.save(table, baseline.start)
        save(component.copy(title = title.trim(), configuration = config.copy(hideEmpty = hide, termStart = config.termStart?.let { table.start },
            week = config.week?.takeIf { it <= table.weeks })))
    }) {
        OutlinedTextField(title, { title = it }, Modifier.fillMaxWidth(), label = { Text("组件名称") }, singleLine = true)
        SettingSwitch("自动隐藏本周无课日", hide) { hide = it }
        SettingSwitch("每次课结束后询问实际行为", receipts) {
            if (it && !permissionGranted && Build.VERSION.SDK_INT >= 33) permission.launch(Manifest.permission.POST_NOTIFICATIONS)
            else { receipts = it; activityStore.enable(it) }
        }
        if (receipts && !permissionGranted) TextButton({
            if (Build.VERSION.SDK_INT >= 33) permission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }) { Text("允许课后回执通知") }
        HorizontalDivider()
        Text("以下设置和课程由同一学期的课程表共享", style = MaterialTheme.typography.labelLarge)
        TextButton({ clearing = true }, enabled = store.selected(config.termStart) == baseline) {
            Text("清空本学期课程表", color = MaterialTheme.colorScheme.error)
        }
        DateButton("第一周周一 · ", table.start) { table = table.copy(start = monday(it)) }
        Step("学期周数", table.weeks, (table.lessons.maxOfOrNull { it.until } ?: 1)..52) {
            table = table.copy(weeks = it)
        }
        HorizontalDivider()
        Text("校历与假期", style = MaterialTheme.typography.titleMedium)
        table.holidays.orEmpty().forEachIndexed { index, holiday ->
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                TextButton({
                    holidayIndex = index
                    holidayDraft = holiday
                }, Modifier.weight(1f)) { Text("${holiday.name} · ${shortDate(holiday.from)}–${shortDate(holiday.until)}") }
                TextButton({ table = table.copy(holidays = table.holidays.orEmpty().filterIndexed { i, _ -> i != index }) }) { Text("移除") }
            }
        }
        TextButton({ holidayIndex = -1; holidayDraft = SchoolHoliday("", table.start) }) { Text("＋ 添加假期") }
        Text("临时课程变动", style = MaterialTheme.typography.titleMedium)
        table.changes.orEmpty().forEach { change ->
            val name = change.lesson?.name ?: table.lessons.find { it.id == change.sourceId }?.name.orEmpty()
            val summary = when {
                change.lesson == null -> "停课 · ${shortDate(change.date)}"
                change.sourceId == null -> "加课 · ${shortDate(change.date)}"
                else -> "调课 · ${shortDate(change.sourceDate ?: change.date)} → ${shortDate(change.date)}"
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("$name · $summary", Modifier.weight(1f))
                TextButton({ table = table.copy(changes = table.changes.orEmpty().filterNot { it.id == change.id }) }) { Text("撤销") }
            }
        }
        HorizontalDivider()
        Text("节次与上下课时间", style = MaterialTheme.typography.titleMedium)
        Text("已有课程使用的周次和节次会保留。", style = MaterialTheme.typography.bodySmall)
        periods.forEachIndexed { index, period ->
            fun update(value: Period) {
                table = table.copy(periods = periods.toMutableList().apply { set(index, value) })
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("第 ${index + 1} 节", Modifier.weight(1f))
                TimeButton(period.start) { update(period.copy(start = it)) }
                Text("至")
                TimeButton(period.end) { update(period.copy(end = it)) }
            }
        }
        Row {
            val next = periods.last().end + 10
            TextButton({ table = table.copy(periods = periods + Period(next, minOf(1439, next + 45))) },
                enabled = periods.size < 24 && next < 1439) { Text("增加一节") }
            TextButton({ table = table.copy(periods = periods.dropLast(1)) },
                enabled = periods.size > (table.lessons.maxOfOrNull { it.last } ?: 1)) { Text("移除末节") }
        }
    }
    holidayDraft?.let { original ->
        HolidayEditor(table, original, { holiday ->
            val list = table.holidays.orEmpty().toMutableList()
            if (holidayIndex < 0) list.add(holiday) else list[holidayIndex] = holiday
            table = table.copy(holidays = list)
            holidayDraft = null
        }, { holidayDraft = null })
    }
}

@Composable
private fun DatedLessonEditor(table: Timetable, original: CourseChange, save: (Timetable) -> Unit, dismiss: () -> Unit) {
    var date by remember { mutableIntStateOf(original.date) }
    var lesson by remember { mutableStateOf(requireNotNull(original.lesson)) }
    val next = remember(table, date, lesson) { table.withChange(original.copy(date = date, lesson = lesson)) }
    val error = when {
        lesson.name.isBlank() -> "请输入课程名称"
        !table.inTerm(date) -> "日期须在学期内"
        !next.changesValid() -> "与当天其他课程有冲突，请调整时间"
        else -> null
    }
    CoursePanel(if (original.sourceId == null) "临时加课" else "调整这次课", dismiss, error, { save(next) }) {
        DateButton("上课日期 · ", date) { date = it }
        OutlinedTextField(lesson.name, { lesson = lesson.copy(name = it) }, Modifier.fillMaxWidth(), label = { Text("课程名称") }, singleLine = true)
        OutlinedTextField(lesson.room, { lesson = lesson.copy(room = it) }, Modifier.fillMaxWidth(), label = { Text("教室") }, singleLine = true)
        OutlinedTextField(lesson.teacher, { lesson = lesson.copy(teacher = it) }, Modifier.fillMaxWidth(), label = { Text("教师") }, singleLine = true)
        Step("开始节次", lesson.first, 1..table.periods.size) { lesson = lesson.copy(first = it, last = maxOf(it, lesson.last)) }
        Step("结束节次", lesson.last, lesson.first..table.periods.size) { lesson = lesson.copy(last = it) }
        Text("${clockText(table.periods[lesson.first - 1].start)} – ${clockText(table.periods[lesson.last - 1].end)}")
        Row {
            colors.forEachIndexed { i, tint ->
                Box(Modifier.weight(1f).aspectRatio(1f).clickable { lesson = lesson.copy(color = i) }
                    .padding(4.dp).background(tint, CircleShape), contentAlignment = Alignment.Center) {
                    if (lesson.color == i) Text("✓", color = Color.White)
                }
            }
        }
        if (table.holiday(date).isNotEmpty()) Text("当天是假期，此次加课或调课仍会显示。")
    }
}

@Composable
private fun HolidayEditor(table: Timetable, original: SchoolHoliday, save: (SchoolHoliday) -> Unit, dismiss: () -> Unit) {
    var holiday by remember { mutableStateOf(original) }
    val error = when {
        holiday.name.isBlank() -> "请输入假期名称"
        !table.inTerm(holiday.from) || !table.inTerm(holiday.until) -> "日期须在学期内"
        else -> null
    }
    CoursePanel("校历假期", dismiss, error, { save(holiday) }) {
        OutlinedTextField(holiday.name, { holiday = holiday.copy(name = it) }, Modifier.fillMaxWidth(), label = { Text("名称") }, singleLine = true)
        DateButton("开始 · ", holiday.from) { holiday = holiday.copy(from = it, until = maxOf(it, holiday.until)) }
        DateButton("结束 · ", holiday.until) { holiday = holiday.copy(until = maxOf(it, holiday.from)) }
        Text("期间的固定课程自动暂停，显式临时加课和调课仍会显示。")
    }
}

@Composable
private fun CourseActivityEditor(session: CourseSession, store: CourseActivityStore, dismiss: () -> Unit) {
    val initial = remember(session.key) { store.entry(session.key) }
    var plan by remember { mutableStateOf(initial.plan) }
    var actual by remember { mutableStateOf(initial.actual) }
    val ended = System.currentTimeMillis() >= session.endAt
    CoursePanel("${session.name} · ${shortDate(session.date)}", dismiss, null, {
        val latest = store.entry(session.key)
        val value = if (actual == initial.actual) latest.copy(plan = plan.trim())
            else CourseActivity(plan.trim(), actual.trim(), if (actual.isBlank()) 0 else System.currentTimeMillis())
        store.save(session.key, value)
        dismiss()
    }) {
        Text("第 ${session.lessons.first().lesson.first}–${session.lessons.last().lesson.last} 节 · ${clockText(session.end)} 下课")
        Text("课前计划", style = MaterialTheme.typography.titleMedium)
        ActivityChoices(plan) { plan = it }
        OutlinedTextField(plan, { plan = it }, Modifier.fillMaxWidth(), label = { Text("计划做什么") })
        if (ended || initial.actual.isNotBlank()) {
            HorizontalDivider()
            Text("实际行为", style = MaterialTheme.typography.titleMedium)
            ActivityChoices(actual) { actual = it }
            OutlinedTextField(actual, { actual = it }, Modifier.fillMaxWidth(), label = { Text("实际做了什么") })
        }
    }
}

@Composable
private fun ActivityChoices(selected: String, choose: (String) -> Unit) {
    Column {
        courseActions.chunked(3).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                row.forEach { label ->
                    FilterChip(selected == label, { choose(label) }, { Text(label) })
                }
            }
        }
    }
}
