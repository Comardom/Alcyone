package com.comardom.alcyone.ui.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.comardom.alcyone.ui.BoardWallpaper

@Composable
internal fun BoardToolbar(
    frosted: Boolean,
    onFrostedChange: (Boolean) -> Unit,
    wallpapers: List<BoardWallpaper>,
    selectedWallpaper: BoardWallpaper?,
    onWallpaperChange: (BoardWallpaper?) -> Unit,
    rememberZoom: Boolean?,
    onRememberZoomChange: (Boolean) -> Unit,
    themeButton: @Composable () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                .toggleable(frosted, role = Role.Switch, onValueChange = onFrostedChange)
                .padding(horizontal = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("磨砂画板", color = MaterialTheme.colorScheme.onSurface)
            Switch(checked = frosted, onCheckedChange = null)
        }
        AppearanceMenu(wallpapers, selectedWallpaper, onWallpaperChange, rememberZoom, onRememberZoomChange)
        themeButton()
    }
}

@Composable
private fun AppearanceMenu(
    wallpapers: List<BoardWallpaper>,
    selected: BoardWallpaper?,
    onSelect: (BoardWallpaper?) -> Unit,
    rememberZoom: Boolean?,
    onRememberZoomChange: (Boolean) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        TextButton(onClick = { expanded = true }) { Text("外观") }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            for (option in listOf(null) + wallpapers) {
                val label = option?.label ?: "跟随主题"
                DropdownMenuItem(
                    text = { Text(if (option == selected) "✓ $label" else label) },
                    onClick = {
                        onSelect(option)
                        expanded = false
                    },
                )
            }
            HorizontalDivider()
            DropdownMenuItem(
                text = { Text("记住缩放位置") },
                enabled = rememberZoom != null,
                trailingIcon = { Switch(checked = rememberZoom == true, onCheckedChange = null) },
                onClick = { onRememberZoomChange(rememberZoom != true) },
            )
        }
    }
}
