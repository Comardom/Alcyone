package com.comardom.alcyone.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.innerShadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Calendar
import java.util.GregorianCalendar

private val Weekdays = listOf("日", "一", "二", "三", "四", "五", "六")

@Composable
fun CalendarBody(modifier: Modifier = Modifier, dark: Boolean = isSystemInDarkTheme()) {
    val today = GregorianCalendar()
    val todayKey = today.dateKey()
    val weeks = remember(todayKey) { monthWeeks(today) }
    var selectedDate by rememberSaveable { mutableStateOf(todayKey) }
    val ink = if (dark) Color(0xFFF0F0F0) else Color(0xFF332B30)
    val mutedInk = if (dark) Color(0xFFA5B1AD) else Color(0xFF625661)
    val cellBrush = Brush.verticalGradient(
        listOf(
            Color.White.copy(alpha = if (dark) 0.09f else 0.20f),
            Color.White.copy(alpha = if (dark) 0.035f else 0.12f),
        ),
    )
    // 保留 appo 的蓝色、粉色渐变，略提亮深端以搭配深色日期文字。
    val selectedBrush = Brush.verticalGradient(
        if (dark) listOf(Color(0xFFF472B6), Color(0xFFEC4899), Color(0xFFE44A8E))
        else listOf(Color(0xFF7198F0), Color(0xFF628CED), Color(0xFF5B82EB)),
    )
    val adjacentMonthBrush = SolidColor(
        if (dark) Color.White.copy(alpha = 0.035f)
        else Color(0xFFC3B9B2).copy(alpha = 0.18f),
    )
    val todayBrush = SolidColor(
        Color.Black.copy(alpha = if (dark) 0.08f else 0.04f),
    )

    Column(
        modifier = modifier.fillMaxWidth().verticalScroll(rememberScrollState()).selectableGroup(),
    ) {
        Row(Modifier.fillMaxWidth().aspectRatio(7f)) {
            for (weekday in Weekdays) {
                CalendarCell(weekday, mutedInk, cellBrush, dark, Modifier.weight(1f))
            }
        }

        for (week in weeks) {
            Row(Modifier.fillMaxWidth().aspectRatio(7f)) {
                for (day in week) {
                    val selected = day.key == selectedDate
                    val recessed = day.key == todayKey && !selected
                    val textColor = when {
                        selected -> Color(0xFF101018)
                        day.inCurrentMonth -> ink
                        else -> mutedInk
                    }
                    CalendarCell(
                        text = day.number.toString(),
                        textColor = textColor,
                        background = when {
                            selected -> selectedBrush
                            recessed -> todayBrush
                            day.inCurrentMonth -> cellBrush
                            else -> adjacentMonthBrush
                        },
                        dark = dark,
                        modifier = Modifier
                            .weight(1f)
                            .selectable(selected, role = Role.RadioButton) { selectedDate = day.key }
                            .semantics { contentDescription = day.label },
                        recessed = recessed,
                    )
                }
            }
        }
    }
}

@Composable
private fun CalendarCell(
    text: String,
    textColor: Color,
    background: Brush,
    dark: Boolean,
    modifier: Modifier = Modifier,
    recessed: Boolean = false,
) {
    // 只有未选中的今天使用内阴影，其余格子共享一条细分隔线。
    val recessedSurface = if (!recessed) Modifier else Modifier.innerShadow(
        shape = RectangleShape,
        shadow = Shadow(
            radius = 3.dp,
            color = Color.Black.copy(alpha = if (dark) 0.32f else 0.18f),
            offset = DpOffset(0.dp, 2.dp),
        ),
    )
    val divider = if (dark) Color.White.copy(alpha = 0.16f) else Color(0xFF463743).copy(alpha = 0.16f)
    Box(
        modifier = modifier
            .fillMaxHeight()
            .background(background)
            .then(recessedSurface)
            .drawBehind {
                val stroke = 0.5.dp.toPx().coerceAtLeast(1f)
                val right = size.width - stroke / 2f
                val bottom = size.height - stroke / 2f
                drawLine(divider, Offset(right, 0f), Offset(right, size.height), stroke)
                drawLine(divider, Offset(0f, bottom), Offset(right, bottom), stroke)
            },
        contentAlignment = Alignment.Center,
    ) {
        Text(text, color = textColor, fontSize = 20.sp)
    }
}

private data class CalendarDay(
    val key: Int,
    val number: Int,
    val inCurrentMonth: Boolean,
    val label: String,
)

private fun monthWeeks(today: Calendar): List<List<CalendarDay>> {
    val currentMonth = today.get(Calendar.MONTH)
    val date = today.clone() as Calendar
    date.set(Calendar.DAY_OF_MONTH, 1)
    val leadingDays = date.get(Calendar.DAY_OF_WEEK) - Calendar.SUNDAY
    val daysInMonth = date.getActualMaximum(Calendar.DAY_OF_MONTH)
    val weekCount = (leadingDays + daysInMonth + 6) / 7
    date.add(Calendar.DAY_OF_MONTH, -leadingDays)

    // 从网格首格逐天生成，系统日历负责跨月、跨年和闰年。
    return List(weekCount * 7) {
        val month = date.get(Calendar.MONTH)
        val day = date.get(Calendar.DAY_OF_MONTH)
        CalendarDay(
            key = date.dateKey(),
            number = day,
            inCurrentMonth = month == currentMonth,
            label = "${date.get(Calendar.YEAR)}年${month + 1}月${day}日",
        ).also { date.add(Calendar.DAY_OF_MONTH, 1) }
    }.chunked(7)
}

// 用完整年月日标识格子，上下月的同号日期也能区分。
private fun Calendar.dateKey(): Int =
    get(Calendar.YEAR) * 10000 + (get(Calendar.MONTH) + 1) * 100 + get(Calendar.DAY_OF_MONTH)
