package com.comardom.alcyone.ui.home

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// Tiles are measured at the unscaled card width, then zoomed to 5–40% by the board.
// Give the primary value its own space so a long calendar name cannot shrink it.
@Composable
internal fun BoardTile(value: String, date: String? = null, title: String? = null) {
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface.copy(.42f)) {
        BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            if (date == null) {
                TileText(value, 164, true, Modifier.fillMaxSize())
            } else if (maxHeight < maxWidth * .38f) {
                Row(Modifier.fillMaxSize().padding(horizontal = 10.dp)) {
                    TileText(date, 44, false, Modifier.weight(1.3f).fillMaxHeight())
                    TileText(value, 60, true, Modifier.weight(1f).fillMaxHeight())
                }
            } else {
                Column(Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                    if (title != null) TileText(title, 34, false, Modifier.weight(.7f, fill = false))
                    TileText(date, 46, false, Modifier.weight(1f, fill = false))
                    TileText(value, 128, true, Modifier.weight(2.4f, fill = false))
                }
            }
        }
    }
}

@Composable
private fun TileText(text: String, maximum: Int, primary: Boolean, modifier: Modifier) {
    Box(modifier, contentAlignment = Alignment.Center) {
        Text(text, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.displayLarge.copy(lineHeight = TextUnit.Unspecified),
            fontWeight = if (primary) FontWeight.SemiBold else FontWeight.Medium,
            color = if (primary) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
            autoSize = TextAutoSize.StepBased(minFontSize = 20.sp, maxFontSize = maximum.sp, stepSize = 2.sp))
    }
}
