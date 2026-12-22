package com.comardom.alcyone.data

import android.app.job.*
import android.content.ComponentName
import android.content.Context
import android.os.PersistableBundle
import com.comardom.alcyone.board.BoardComponent
import com.comardom.alcyone.board.ComponentConfiguration
import com.comardom.alcyone.calendar.dateKey
import com.google.gson.Gson
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.text.SimpleDateFormat
import java.util.*

internal fun List<BoardComponent>.assistantEnabled() =
    any { !it.hidden && it.configuration == ComponentConfiguration.Assistant }

internal object AssistantJobs {
    private const val PERIODIC = 6901
    private const val ONCE = 6902
    fun prefs(context: Context) = context.getSharedPreferences("assistant", Context.MODE_PRIVATE)
    fun active(context: Context) = prefs(context).getBoolean("active", false)
    private fun job(context: Context, id: Int) =
        JobInfo.Builder(id, ComponentName(context, AssistantService::class.java))
            .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)

    fun sync(context: Context, enabled: Boolean) {
        val changed = enabled != active(context)
        val scheduler = context.getSystemService(JobScheduler::class.java) ?: return
        if (changed) {
            prefs(context).edit().putBoolean("active", enabled).apply()
            CourseReceiptScheduler(context).schedule()
        }
        if (!enabled) {
            scheduler.cancel(PERIODIC)
            scheduler.cancel(ONCE)
            return
        }
        if (scheduler.getPendingJob(PERIODIC) == null) {
            val periodic = job(context, PERIODIC).setPersisted(true).setPeriodic(60 * 60_000L).build()
            if (scheduler.schedule(periodic) != JobScheduler.RESULT_SUCCESS) {
                prefs(context).edit().putString("error", "无法注册每小时分析").apply()
            }
        }
        if (changed) request(context, "首次")
    }

    fun request(context: Context, reason: String) {
        if (!active(context)) return
        val scheduler = context.getSystemService(JobScheduler::class.java) ?: return
        prefs(context).edit().remove("error").apply()
        val extras = PersistableBundle().apply { putString("reason", reason) }
        val task = job(context, ONCE).setExtras(extras)
        // Let the user answer the course receipt before sampling it.
        if (reason == "课后") task.setMinimumLatency(60_000L)
        if (scheduler.schedule(task.build()) != JobScheduler.RESULT_SUCCESS) {
            prefs(context).edit().putString("error", "系统暂未接受分析任务").apply()
        }
    }
}

internal fun planningData(now: GregorianCalendar, records: List<Schedule>, terms: List<Timetable>,
    activity: (String) -> CourseActivity): String? {
    fun clockText(minutes: Int) = String.format(Locale.ROOT, "%02d:%02d", minutes / 60, minutes % 60)
    val today = now.dateKey()
    val days = (0..1).map { shiftDay(today, it) }
    val events = days.flatMap { day ->
        agendaEntries(day, today, records, false)[day].orEmpty().map { (item, rule) ->
            val done = if (rule == null) item.done(day) else (if (rule.once) item.date else day) in rule.confirmations
            mapOf("日期" to day, "日程" to item.label.take(80), "开始" to item.start?.let(::clockText),
                "提醒" to rule?.minute?.let(::clockText), "已完成" to done)
        }
    }.take(40)
    val classes = days.flatMap { day -> terms.flatMap { table ->
        table.sessions(day).map { session ->
            val entry = activity(session.key)
            val start = table.periods[session.lessons.first().lesson.first - 1].start
            mapOf("日期" to day, "课程" to session.name.take(80), "开始" to clockText(start),
                "结束" to clockText(session.end), "计划" to entry.plan.take(80), "实际" to entry.actual.take(80))
        }
    } }.take(32)
    if (events.isEmpty() && classes.isEmpty()) return null
    return Gson().toJson(mapOf("本地时间" to SimpleDateFormat("yyyy-MM-dd HH:mm Z", Locale.CHINA).apply {
        timeZone = now.timeZone
    }.format(now.time), "日程" to events, "课程" to classes))
}

class AssistantService : JobService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val running = mutableMapOf<Int, Job>()
    private val lock = Mutex()

    override fun onStartJob(params: JobParameters): Boolean {
        val reason = params.extras.getString("reason") ?: "定期"
        running[params.jobId] = scope.launch(start = CoroutineStart.LAZY) {
            try {
                withContext(Dispatchers.IO) { lock.withLock { analyze(reason) } }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (AssistantJobs.active(this@AssistantService)) AssistantJobs.prefs(this@AssistantService)
                    .edit().putString("error", (e as? AnalysisError)?.hint ?: "分析失败，请检查网络和 AI 设置").apply()
            } finally {
                if (isActive) {
                    running.remove(params.jobId)
                    jobFinished(params, false)
                }
            }
        }
        running.getValue(params.jobId).start()
        return true
    }

    private suspend fun analyze(reason: String) {
        if (!AssistantJobs.active(this) || !FreeBoardPreferences(this).load().components.assistantEnabled()) return
        val prefs = AssistantJobs.prefs(this)
        if (reason == "定期" && System.currentTimeMillis() - prefs.getLong("time", 0) in 0..900000L) return
        val data = planningData(GregorianCalendar(), ScheduleRepository(this).records.first(),
            TimetableStore.readAll(this), CourseActivityStore(this)::entry)
        currentCoroutineContext().ensureActive()
        if (!AssistantJobs.active(this)) return
        val result = if (data == null) "今明两天暂无日程或课程。" else AnalysisStore(this).plan(data)
        currentCoroutineContext().ensureActive()
        if (AssistantJobs.active(this)) prefs.edit().putString("result", result).putString("reason", reason)
            .putLong("time", System.currentTimeMillis()).remove("error").apply()
    }

    override fun onStopJob(params: JobParameters): Boolean {
        running.remove(params.jobId)?.cancel()
        return AssistantJobs.active(this) && !params.isPeriodicJob()
    }

    private fun JobParameters.isPeriodicJob() = extras.getString("reason") == null

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}
