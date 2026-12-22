package com.comardom.alcyone.ui.home

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.comardom.alcyone.data.ScheduleIcon

// Filled SVG silhouettes in a 24 × 24 viewBox. Interior cutouts use even-odd fill.
internal val ScheduleIcon?.svgPath: String get() = when (this) {
    ScheduleIcon.Birthday -> "M3 21V13Q3 11 5 11H19Q21 11 21 13V21Z M4 15Q6 18 8 15Q10 18 12 15Q14 18 16 15Q18 18 20 15V14Q18 16 16 14Q14 16 12 14Q10 16 8 14Q6 16 4 14Z M6 10V6H8V10Z M11 10V5H13V10Z M16 10V6H18V10Z M6 5Q5 3 7 1Q9 3 8 5Z M11 4Q10 2 12 0Q14 2 13 4Z M16 5Q15 3 17 1Q19 3 18 5Z"
    ScheduleIcon.Trip -> "M5 5H8V3Q8 2 10 2H14Q16 2 16 3V5H19Q22 5 22 8V18Q22 21 19 21H5Q2 21 2 18V8Q2 5 5 5Z M10 5H14V4H10Z M6 7H8V19H6Z M16 7H18V19H16Z"
    null, ScheduleIcon.Meal -> "M3 2H5V8H6V2H8V8H9V2H11V9Q11 12 8 13V22H6V13Q3 12 3 9Z M18 2Q21 2 21 5V22H18V14H15V8Q15 4 18 2Z"
    ScheduleIcon.Shopping -> "M1 3H5L6 6H23L20 16H8L4 5H1Z M8 8L9 11H19L20 8Z M9 18A2 2 0 1 0 9 22A2 2 0 1 0 9 18Z M19 18A2 2 0 1 0 19 22A2 2 0 1 0 19 18Z"
    ScheduleIcon.Gift -> "M2 8H22V12H2Z M4 13H11V22H4Z M13 13H20V22H13Z M11 7H7C1 7 4 -1 9 3L12 6L15 3C20 -1 23 7 17 7H13V12H11Z M7 5H10L8 4Q6 3 7 5Z M14 5H17Q18 3 16 4Z"
    ScheduleIcon.Medicine -> "M4 12L12 4Q17 -1 21 3Q25 7 20 12L12 20Q7 25 3 21Q-1 17 4 12Z M12 7L7 12L12 17L17 12Q21 8 19 5Q16 3 12 7Z"
    ScheduleIcon.Study -> "M2 4Q8 2 11 5V21Q7 17 2 19Z M13 5Q16 2 22 4V19Q17 17 13 21Z M4 8L9 9V11L4 10Z M15 9L20 8V10L15 11Z"
    ScheduleIcon.Run -> "M16 1A3 3 0 1 0 16 7A3 3 0 1 0 16 1Z M12 8Q14 7 15 9L18 12H22V15H16L13 12L11 16L16 18V23H13V20L8 18L6 22H1V19H4L8 10L5 11L3 15H0L3 8Z"
    ScheduleIcon.Injection -> "M2 22L7 17L5 15L14 6L12 4L14 2L17 5L20 2L22 4L19 7L22 10L20 12L18 10L9 19L7 19L3 23Z M9 12L11 14L12 13L10 11Z M12 9L14 11L15 10L13 8Z"
    ScheduleIcon.Milk -> "M10 1Q12 -1 14 1L15 4H9Z M7 5H17V8H7Z M7 9H17V21Q17 23 15 23H9Q7 23 7 21Z M9 12H13V14H9Z M9 16H12V18H9Z"
    ScheduleIcon.Pet -> "M5 15Q5 13 9 10Q12 7 15 10Q19 13 19 15Q22 20 17 22Q15 23 12 20Q9 23 7 22Q2 20 5 15Z M2 5Q5 3 6 7Q7 11 4 11Q1 10 2 5Z M7 1Q11 0 11 5Q11 8 8 7Q5 5 7 1Z M15 1Q19 0 18 5Q17 8 14 7Q12 5 15 1Z M20 5Q23 3 23 7Q23 11 20 11Q17 10 20 5Z"
    ScheduleIcon.Pad -> "M8 1Q12 -1 16 1Q19 3 17 8L21 9V15L17 16Q19 21 16 23Q12 25 8 23Q5 21 7 16L3 15V9L7 8Q5 3 8 1Z M10 6Q9 12 10 18H14Q15 12 14 6Z"
    ScheduleIcon.Meeting -> "M8 5V2H16V5H22V11L14 13V11H10V13L2 11V5Z M10 5H14V4H10Z M2 13L10 15V17H14V15L22 13V22H2Z M11 12H13V16H11Z"
    ScheduleIcon.Exam -> "M3 2H18V6L15 9V5H6V20H14L18 16V23H3Z M8 7H13V9H8Z M8 11H11V13H8Z M10 19L11 15L20 6L23 9L14 18Z"
    ScheduleIcon.Train -> "M6 3Q6 1 12 1Q18 1 18 3Q21 4 21 7V16Q21 20 17 20L20 23H16L14 20H10L8 23H4L7 20Q3 20 3 16V7Q3 4 6 3Z M6 6V12H11V6Z M13 6V12H18V6Z M7 15A1.5 1.5 0 1 0 7 18A1.5 1.5 0 1 0 7 15Z M17 15A1.5 1.5 0 1 0 17 18A1.5 1.5 0 1 0 17 15Z"
    ScheduleIcon.Flight -> "M10 8V3Q12 -1 14 3V8L23 13V16L14 14V18L18 21V23L12 21L6 23V21L10 18V14L1 16V13Z"
    ScheduleIcon.Coffee -> "M2 9H17V11H20Q24 11 23 15Q22 19 17 19H13Q11 21 8 21Q2 21 2 14Z M17 13V17Q21 17 21 14Q21 13 19 13Z M1 22H20V24H1Z M5 1H7L6 4L8 7H6L4 4Z M11 1H13L12 4L14 7H12L10 4Z"
    ScheduleIcon.Movie -> "M2 10H22V23H2Z M9 13V20L15 16.5Z M1 5L21 1L22 7L2 11Z M5 5L8 8L10 7L7 4Z M14 3L17 6L19 5L16 2Z"
    ScheduleIcon.Music -> "M9 4L21 1V17Q21 20 17 21Q13 22 13 19Q13 16 18 15V7L12 9V20Q12 23 7 23Q3 23 3 20Q3 17 9 17Z"
    ScheduleIcon.Laundry -> "M8 2Q12 8 16 2L24 7L20 13L17 11V23H7V11L4 13L0 7Z"
    ScheduleIcon.Package -> "M12 1L23 7V18L12 24L1 18V7Z M4 7L12 11L20 7L17 5L9 9L7 8L15 4L12 3Z M3 10V17L11 21V13Z M13 13V21L21 17V10L18 12V16L16 17V13Z"
    ScheduleIcon.Payment -> "M2 4H22Q24 4 24 6V18Q24 20 22 20H2Q0 20 0 18V6Q0 4 2 4Z M2 8H22V11H2Z M3 14H10V17H3Z"
    ScheduleIcon.Sleep -> "M15 2Q7 5 9 12Q11 19 21 16Q17 24 8 22Q0 20 1 11Q2 4 10 2Z M18 1L19 5L23 6L19 7L18 11L17 7L13 6L17 5Z"
    ScheduleIcon.Appointment -> "M4 2H20V21H23V23H1V21H4Z M10 5V9H6V12H10V16H14V12H18V9H14V5Z M10 18V23H14V18Z"
}

@Composable
internal fun ScheduleSymbol(icon: ScheduleIcon?, modifier: Modifier, description: String? = icon?.label) {
    val path = remember(icon) {
        PathParser().parsePathString(icon.svgPath).toPath().apply { fillType = PathFillType.EvenOdd }
    }
    val badge = icon?.symbolColor() ?: Color(0xFFE2E3E5)
    val ink = if (icon == null) Color(0xFF81858B) else Color.White
    Canvas(if (description == null) modifier else modifier.semantics { contentDescription = description }) {
        drawCircle(badge, radius = size.minDimension / 2f)
        val glyphScale = size.minDimension * .60f / 24f
        // Use a centered 24-unit viewBox within the colored disk.
        val glyphSize = 24f * glyphScale
        translate((size.width - glyphSize) / 2f, (size.height - glyphSize) / 2f) {
            scale(glyphScale, pivot = Offset.Zero) { drawPath(path, ink) }
        }
    }
}

private fun ScheduleIcon.symbolColor(): Color = when (this) {
    ScheduleIcon.Birthday, ScheduleIcon.Gift, ScheduleIcon.Medicine, ScheduleIcon.Appointment,
    ScheduleIcon.Music -> Color(0xFFE94C54)
    ScheduleIcon.Trip, ScheduleIcon.Train, ScheduleIcon.Injection, ScheduleIcon.Milk,
    ScheduleIcon.Flight -> Color(0xFF427DE0)
    ScheduleIcon.Meal, ScheduleIcon.Run, ScheduleIcon.Coffee, ScheduleIcon.Pet,
    ScheduleIcon.Payment -> Color(0xFF79AD26)
    ScheduleIcon.Shopping, ScheduleIcon.Study, ScheduleIcon.Exam, ScheduleIcon.Sleep,
    ScheduleIcon.Movie -> Color(0xFF9555CC)
    ScheduleIcon.Pad, ScheduleIcon.Meeting -> Color(0xFFDB627E)
    ScheduleIcon.Laundry, ScheduleIcon.Package -> Color(0xFFE5AE29)
}
