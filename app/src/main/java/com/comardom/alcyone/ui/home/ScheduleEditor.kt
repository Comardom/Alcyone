package com.comardom.alcyone.ui.home

import com.comardom.alcyone.ui.DateFlip
import com.comardom.alcyone.ui.FlipPlayback
import com.comardom.alcyone.ui.dateFlip
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.AbsoluteAlignment
import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.selection.selectable
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.graphics.SolidColor
import com.comardom.alcyone.data.AnalysisStore
import com.comardom.alcyone.data.AnalysisError
import com.comardom.alcyone.data.Reminder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.comardom.alcyone.data.forEditor
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.draw.clipToBounds
import com.comardom.alcyone.data.ScheduleIcon
import com.comardom.alcyone.data.Schedule
import com.comardom.alcyone.ui.BoardBackdropStyle
import com.comardom.alcyone.ui.CalendarGlass
import com.comardom.alcyone.ui.boardBackdrop
import com.comardom.alcyone.ui.DialBar
import com.comardom.alcyone.ui.DialButton
import com.comardom.alcyone.board.DialSide
import com.comardom.alcyone.board.TILE_SCALE
import com.comardom.alcyone.calendar.calendarCellHeight
import androidx.compose.ui.graphics.TransformOrigin
import com.comardom.alcyone.board.DialAxis
import kotlin.math.roundToInt

@Composable
internal fun ScheduleEditor(
    original: Schedule,
    floating: Boolean,
    barHeight: Int,
    flip: DateFlip?,
    playback: FlipPlayback,
    closing: Boolean,
    closed: () -> Unit,
    boardScale: Double,
    existing: Boolean,
    backdrop: BoardBackdropStyle,
    busy: Boolean,
    side: DialSide,
    onSideChange: (DialSide) -> Unit,
    save: (Schedule, Boolean) -> Unit,
    dismiss: () -> Unit,
) {
    var draft by rememberSaveable(original.id) { mutableStateOf(original.forEditor()) }
    var content by rememberSaveable(original.id) { mutableStateOf(original.content) }
    var deleting by remember { mutableStateOf(false) }
    val item = draft.edited(content)
    val glass = remember(backdrop.dark) { CalendarGlass(backdrop.dark) }
    var palette by rememberSaveable(original.id) { mutableStateOf(false) }
    var sheetBounds by remember { mutableStateOf(Rect.Zero) }
    val focus = LocalFocusManager.current
    var showTiming by rememberSaveable { mutableStateOf(false) }

    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var job by remember { mutableStateOf<Job?>(null) }
    var before by rememberSaveable(original.id) { mutableStateOf<Schedule?>(null) }
    var analyzed by rememberSaveable(original.id) { mutableStateOf<Schedule?>(null) }
    var confirmUndo by remember { mutableStateOf(false) }
    var raw by rememberSaveable(original.id) { mutableStateOf("") }
    var proposals by rememberSaveable(original.id) { mutableStateOf(arrayListOf<Reminder>()) }
    var analysisError by remember { mutableStateOf<String?>(null) }
    var twoLines by remember { mutableStateOf(false) }
    fun restoreInput() {
        draft = before ?: return
        content = raw
        proposals = arrayListOf()
        before = null
        analyzed = null
        raw = ""
        confirmUndo = false
    }
    fun analyze() {
        focus.clearFocus()
        if (job != null) {
            job?.cancel()
            job = null
            return
        }
        if (before != null) {
            if (analyzed != item) confirmUndo = true else restoreInput()
            return
        }
        val snapshot = draft
        val input = content
        job = scope.launch {
            try {
                val result = AnalysisStore(context).analyze(snapshot, input)
                if (draft != snapshot || content != input) {
                    analysisError = "分析期间已修改日程，保留了你的编辑。请重新分析。"
                } else {
                    before = snapshot
                    raw = input
                    analyzed = result.draft.edited(result.input)
                    content = result.input
                    draft = result.draft
                    proposals = ArrayList(result.suggestions)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: AnalysisError) {
                analysisError = e.hint
            } catch (_: java.io.IOException) {
                analysisError = "连接失败或超时，请检查网络和接口地址。"
            } catch (_: Exception) {
                analysisError = "服务未返回可用的单条日程，请检查模型或换个说法。"
            } finally {
                if (job === coroutineContext[Job]) job = null
            }
        }
    }
    var pending by rememberSaveable { mutableStateOf<Schedule?>(null) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        pending?.let { save(it, false) }
        pending = null
    }
    EditorHost(floating, barHeight, side, dismiss) {
        EditorViewport(
            modifier = Modifier.onGloballyPositioned { sheetBounds = it.boundsInWindow() }
                .then(if (floating) Modifier.dateFlip(flip, closing, boardScale < TILE_SCALE, backdrop, playback, closed) else Modifier),
            floating = floating,
            initialScale = boardScale,
            backdrop = backdrop,
            glass = glass,
            busy = busy,
            side = side,
            onSideChange = onSideChange,
            canSave = item.canSave && job == null,
            onCancel = dismiss,
            onSave = {
                if (Build.VERSION.SDK_INT >= 33 && item.reminders.any { it.enabled && (!it.systemClock || it.backupRing) && it.minute != null } &&
                    context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                ) {
                    pending = item
                    permission.launch(Manifest.permission.POST_NOTIFICATIONS)
                } else save(item, false)
            },
        ) {
            Column(Modifier.fillMaxWidth()) {
                val fieldColors = TextFieldDefaults.colors(
                    focusedContainerColor = Color.Transparent,
                    unfocusedContainerColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent,
                    focusedTextColor = glass.ink,
                    unfocusedTextColor = glass.ink,
                )
                if (draft.end != null || draft.endDate != draft.date) {
                    TextButton({ showTiming = !showTiming }, Modifier.scheduleRow(glass)) {
                        Text(if (showTiming) "收起结束时间" else "日程时间 · ${draft.timeText(draft.date)}")
                    }
                    if (showTiming) {
                        Row(Modifier.scheduleRow(glass).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                            DateButton("结束 ", draft.endDate) { draft = draft.copy(endDate = it) }
                            if (draft.end != null) TimeButton(draft.end) { draft = draft.copy(end = it) }
                        }
                    }
                    if (!item.validTime) Box(Modifier.scheduleRow(glass), contentAlignment = Alignment.Center) {
                        Text("请检查结束时间", color = MaterialTheme.colorScheme.error)
                    }
                }
                val dateChanged = before?.let { it.date != draft.date || it.start != draft.start } == true
                Row(Modifier.scheduleRow(glass).background(if (dateChanged) MaterialTheme.colorScheme.primary.copy(.12f) else Color.Transparent),
                    verticalAlignment = Alignment.CenterVertically) {
                    DateButton("", draft.date, compact = draft.start != null && draft.date / 10000 == java.util.Calendar.getInstance()[java.util.Calendar.YEAR]) { day ->
                        draft = draft.copy(date = day, endDate = if (draft.endDate == draft.date) day else maxOf(day, draft.endDate))
                    }
                    if (draft.start != null) TimeButton(draft.start) { draft = draft.copy(start = it) }
                    Box(Modifier.width(1.dp).fillMaxHeight(.5f).background(glass.divider))
                    TextField(draft.notes, { draft = draft.copy(notes = it) }, Modifier.weight(1f),
                        placeholder = { Text("备注") }, singleLine = true, colors = fieldColors)
                }
                TextField(draft.location, { draft = draft.copy(location = it) },
                    Modifier.scheduleRow(glass), placeholder = { Text("添加地点") },
                    singleLine = true, colors = fieldColors)
                if (existing) {
                    TextButton({ deleting = true }, Modifier.scheduleRow(glass), enabled = !busy) {
                        Text("删除日程", color = MaterialTheme.colorScheme.error)
                    }
                }
                ReminderList(draft, glass, proposals, { ignored ->
                    proposals = ArrayList(proposals.filterNot { it.id == ignored.id })
                }) { draft = it }
                BoxWithConstraints(Modifier.fillMaxWidth()) {
                    val buttonSide = with(LocalDensity.current) { calendarCellHeight(constraints.maxWidth).toDp() }
                    Row(Modifier.scheduleRow(glass, if (twoLines) 2 else 1)
                        .background(if (before != null) MaterialTheme.colorScheme.primary.copy(.07f) else Color.Transparent),
                        verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(buttonSide)
                            .border(0.5.dp, glass.divider).clickable(role = Role.Button) {
                                focus.clearFocus(); palette = true
                            }, contentAlignment = Alignment.Center) {
                            ScheduleSymbol(draft.icon,
                                Modifier.size(buttonSide * .70f), draft.icon?.let { "更换图标，当前为${it.label}" } ?: "选择图标")
                        }
                        BasicTextField(
                            value = content, onValueChange = { content = it },
                            modifier = Modifier.weight(1f).semantics { contentDescription = "日程内容" },
                            textStyle = MaterialTheme.typography.titleMedium.copy(color = glass.ink, textAlign = TextAlign.Center),
                            cursorBrush = SolidColor(glass.ink), maxLines = 2,
                            onTextLayout = { twoLines = it.lineCount > 1 || it.didOverflowHeight },
                            decorationBox = { field ->
                                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                                    if (content.isEmpty() && draft.icon == null) Text("写下日程，或选图标",
                                        color = glass.mutedInk, maxLines = 1)
                                    field()
                                }
                            },
                        )
                        val action = when {
                            job != null -> "停止分析"
                            before != null -> "撤销分析"
                            else -> "AI 分析"
                        }
                        val enabled = !busy && (content.isNotBlank() || before != null || job != null)
                        Box(Modifier.size(buttonSide).border(0.5.dp, glass.divider)
                            .clickable(enabled = enabled, role = Role.Button, onClick = ::analyze)
                            .semantics { contentDescription = action }, contentAlignment = Alignment.Center) {
                            if (job != null) CircularProgressIndicator(Modifier.size(buttonSide * .4f), strokeWidth = 2.dp)
                            else Text(if (before != null) "撤销" else "AI", color = if (enabled) glass.ink else glass.mutedInk.copy(.55f),
                                fontSize = if (before != null) 12.sp else 14.sp)
                        }
                    }
                }
            }
        }
        if (palette && !sheetBounds.isEmpty) IconPalette(draft.icon, glass, backdrop, sheetBounds, close = { palette = false }) {
            draft = draft.copy(icon = it)
            palette = false
        }
        if (confirmUndo) GlassDialog(onDismissRequest = { confirmUndo = false },
            title = { Text("恢复分析前的日程？") },
            text = { Text("分析后做的修改和采纳的建议也会撤销。") },
            confirmButton = { TextButton(::restoreInput) { Text("恢复") } },
            dismissButton = { TextButton({ confirmUndo = false }) { Text("保留修改") } })
        analysisError?.let { message ->
            GlassDialog(onDismissRequest = { analysisError = null }, title = { Text("AI 日程分析") },
                text = {
                    SelectionContainer {
                        Text(message, Modifier.verticalScroll(rememberScrollState()))
                    }
                }, confirmButton = { TextButton({ analysisError = null }) { Text("知道了") } })
        }
        if (deleting) {
            val hasClock = remember(original.id) {
                original.reminders.any { it.systemClock } ||
                    com.comardom.alcyone.data.ClockLog(context).load().any { it.plan.scheduleId == original.id && it.sent.isNotEmpty() }
            }
            GlassDialog(
                onDismissRequest = { deleting = false },
                title = { Text("删除「${original.label}」？", maxLines = 2) },
                text = { Text(if (hasClock)
                    "将停止后续发送，并按标签尝试解除这条日程已发送的单次闹钟，可能打开时钟。重复闹钟需要在时钟中手动关闭。"
                    else "所有日程卡将同步移除这条记录。") },
                confirmButton = { TextButton({ save(original, true) }, enabled = !busy) { Text("删除") } },
                dismissButton = { TextButton({ deleting = false }) { Text("取消") } },
            )
        }
    }
}

@Composable
private fun EditorHost(
    floating: Boolean,
    barHeight: Int,
    side: DialSide,
    dismiss: () -> Unit,
    content: @Composable () -> Unit,
) {
    if (!floating) {
        Dialog(
            onDismissRequest = dismiss,
            properties = DialogProperties(
                usePlatformDefaultWidth = false,
                decorFitsSystemWindows = false,
                dismissOnClickOutside = false,
            ),
            content = content,
        )
        return
    }
    BackHandler(onBack = dismiss)
    Box(Modifier.fillMaxSize()) {
        // A sibling behind the sheet catches only taps on the exposed board.
        Box(Modifier.matchParentSize().clickable(
            interactionSource = remember { MutableInteractionSource() },
            indication = null, onClickLabel = "关闭日程编辑", onClick = dismiss,
        ))
        Box(
            Modifier.fillMaxSize().imePadding()
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top))
                .padding(bottom = with(LocalDensity.current) { barHeight.toDp() }),
            contentAlignment = if (side == DialSide.Left) AbsoluteAlignment.BottomLeft else AbsoluteAlignment.BottomRight,
        ) { content() }
    }
}

internal fun editorScale(scale: Double, travel: Double, initial: Double = 1.0): Double =
    DialAxis.Editor.scale(scale, travel).coerceIn(minOf(0.6, initial), maxOf(1.0, initial))

// Fit both full-width rows above the wheel, even with the IME visible.
// Keep room for both labels and leave the scrolling form usable on short screens.
internal fun actionScale(scale: Double, widthDp: Double, heightDp: Double): Double =
    minOf(scale, maxOf(1.0, minOf(widthDp / 192.0, heightDp / 240.0)))

private fun Modifier.editorActions(scale: Double) = layout { measurable, constraints ->
    val width = constraints.maxWidth
    val factor = actionScale(scale, width / density.toDouble(), constraints.maxHeight / density.toDouble())
    val baseWidth = (width / maxOf(1.0, factor)).roundToInt()
    // Reflow horizontally only. Deriving height from baseWidth would cancel the zoom.
    val cell = calendarCellHeight(width).coerceAtMost((constraints.maxHeight / (4 * factor)).toInt())
    val actions = measurable.measure(Constraints.fixed(baseWidth, cell * 2))
    val scaledWidth = (actions.width * factor).roundToInt()
    val scaledHeight = (actions.height * factor).roundToInt().coerceIn(constraints.minHeight, constraints.maxHeight)
    layout(width, scaledHeight) {
        actions.placeWithLayer((width - scaledWidth) / 2, 0) {
            transformOrigin = TransformOrigin(0f, 0f)
            scaleX = factor.toFloat()
            scaleY = factor.toFloat()
            clip = true
        }
    }
}

@Composable
private fun EditorViewport(
    modifier: Modifier,
    floating: Boolean,
    initialScale: Double,
    backdrop: BoardBackdropStyle,
    glass: CalendarGlass,
    busy: Boolean,
    side: DialSide,
    onSideChange: (DialSide) -> Unit,
    canSave: Boolean,
    onCancel: () -> Unit,
    onSave: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    var localScale by rememberSaveable { mutableDoubleStateOf(initialScale) }
    // Below 100% scale the complete sheet. Above 100% keep the viewport
    // screen-wide and scroll the enlarged content toward the active hand.
    val scale = if (floating) maxOf(1.0, initialScale) else localScale
    val sheet = if (floating) {
        modifier.pointerInput(Unit) {
            // Keep touches on non-interactive parts of the sheet off the dismiss layer.
            awaitPointerEventScope { while (true) awaitPointerEvent() }
        }.layout { measurable, constraints ->
            val factor = initialScale.coerceAtMost(1.0)
            val baseWidth = constraints.maxWidth
            val child = measurable.measure(Constraints.fitPrioritizingWidth(
                minWidth = baseWidth, maxWidth = baseWidth, minHeight = 0,
                maxHeight = (constraints.maxHeight / factor).roundToInt(),
            ))
            layout((baseWidth * factor).roundToInt(), (child.height * factor).roundToInt()) {
                child.placeWithLayer(0, 0) {
                    transformOrigin = TransformOrigin(0f, 0f)
                    scaleX = factor.toFloat()
                    scaleY = factor.toFloat()
                    clip = true
                }
            }
        }
    } else modifier.fillMaxSize().boardBackdrop(backdrop).safeDrawingPadding().imePadding()
    Column(sheet) {
        // Scroll from the bottom so typing and saving remain within reach.
        // Report the transformed size to both scroll axes, including zoom above 100%.
        BoxWithConstraints(Modifier.weight(1f, fill = !floating).fillMaxWidth().clipToBounds()) {
            val width = constraints.maxWidth
            val height = constraints.maxHeight
            val left = side == DialSide.Left
            val horizontal = rememberScrollState()
            val vertical = rememberScrollState()
            Column(
                modifier = (if (floating) Modifier.fillMaxWidth() else Modifier.fillMaxSize())
                    .horizontalScroll(horizontal, reverseScrolling = !left)
                    .verticalScroll(vertical, reverseScrolling = true)
                    .layout { measurable, _ ->
                        val sheet = measurable.measure(Constraints(minWidth = width, maxWidth = width, minHeight = if (floating) 0 else height))
                        val w = (sheet.width * scale).roundToInt()
                        val h = (sheet.height * scale).roundToInt()
                        layout(maxOf(width, w), if (floating) h else maxOf(height, h)) {
                            sheet.placeWithLayer(if (left) 0 else maxOf(0, width - w), if (floating) 0 else maxOf(0, height - h)) {
                                transformOrigin = TransformOrigin(0f, 0f)
                                scaleX = scale.toFloat()
                                scaleY = scale.toFloat()
                                clip = true
                            }
                        }
                    },
                verticalArrangement = Arrangement.Bottom,
                content = content,
            )
        }
        Column(Modifier.editorActions(scale)) {
            val row = Modifier.weight(1f).scheduleRow(glass)
            TextButton(
                onClick = onSave, enabled = !busy && canSave, modifier = row,
                shape = androidx.compose.ui.graphics.RectangleShape,
                colors = ButtonDefaults.textButtonColors(containerColor = MaterialTheme.colorScheme.primary.copy(.10f)),
            ) { Text(if (busy) "保存中" else "保存", style = MaterialTheme.typography.titleMedium) }
            TextButton(
                onClick = onCancel, enabled = !busy, modifier = row,
                shape = androidx.compose.ui.graphics.RectangleShape,
                colors = ButtonDefaults.textButtonColors(contentColor = glass.ink),
            ) { Text("取消") }
        }
        if (floating) return@Column
        DialBar(
            frosted = backdrop.blurredImage != null,
            onStart = { hand ->
                if (!busy) onSideChange(hand)
                !busy
            },
            onTravel = { travel ->
                val before = scale
                localScale = editorScale(before, travel, initialScale)
                DialAxis.Editor.travel(before, localScale)
            },
            onEnd = {},
        ) {
            DialButton((scale * 100).roundToInt(), backdrop) { localScale = 1.0 }
        }
    }
}

@Composable
private fun IconPalette(
    selected: ScheduleIcon?, glass: CalendarGlass, backdrop: BoardBackdropStyle, sheetBounds: Rect,
    close: () -> Unit, choose: (ScheduleIcon?) -> Unit,
) {
    val density = LocalDensity.current
    val width = with(density) { (sheetBounds.width * 6f / 7f).toDp() }
    val cell = width / 6
    val position = remember(sheetBounds) {
        object : PopupPositionProvider {
            override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize,
                layoutDirection: LayoutDirection, popupContentSize: IntSize): IntOffset {
                val x = (sheetBounds.center.x - popupContentSize.width / 2f).roundToInt()
                val y = (sheetBounds.center.y - popupContentSize.height / 2f).roundToInt()
                return IntOffset(x.coerceIn(0, (windowSize.width - popupContentSize.width).coerceAtLeast(0)),
                    y.coerceIn(0, (windowSize.height - popupContentSize.height).coerceAtLeast(0)))
            }
        }
    }
    Popup(popupPositionProvider = position, onDismissRequest = close, properties = PopupProperties(focusable = true)) {
        Column(Modifier.width(width).clipToBounds().boardBackdrop(backdrop)
            .border(0.5.dp, glass.divider).verticalScroll(rememberScrollState())) {
            ScheduleIcon.entries.chunked(6).forEach { line ->
                Row(Modifier.fillMaxWidth()) {
                    line.forEach { icon ->
                        val checked = icon == selected
                        Box(Modifier.weight(1f).height(cell)
                            .background(if (checked) MaterialTheme.colorScheme.primary.copy(.16f) else Color.Transparent)
                            .selectable(checked, role = Role.RadioButton) { choose(if (checked) null else icon) },
                            contentAlignment = Alignment.Center) {
                            ScheduleSymbol(icon,
                                Modifier.size(cell * .72f), if (checked) "清除${icon.label}" else icon.label)
                        }
                    }
                }
            }
        }
    }
}
