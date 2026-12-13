package com.comardom.alcyone.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.comardom.alcyone.R

@Composable
internal fun DebugThemeButton(
    dark: Boolean,
    currentMode: String,
    actionLabel: String,
    onClick: () -> Unit,
) {
    val progress by animateFloatAsState(if (dark) 1f else 0f, tween(350), label = "日月切换")
    Box(
        modifier = Modifier
            .size(56.dp)
            .clickable(role = Role.Button, onClickLabel = actionLabel, onClick = onClick)
            .semantics {
                contentDescription = "主题调试"
                stateDescription = currentMode
            },
        contentAlignment = Alignment.Center,
    ) {
        // 复现网页的日月叠放：淡出时缩小并旋转 60°。
        Image(
            painter = painterResource(R.drawable.theme_moon),
            contentDescription = null,
            modifier = Modifier.size(29.dp).graphicsLayer {
                alpha = 1f - progress
                scaleX = 1f - 0.5f * progress
                scaleY = scaleX
                rotationZ = 60f * progress
            },
        )
        Image(
            painter = painterResource(R.drawable.theme_sun),
            contentDescription = null,
            modifier = Modifier.size(29.dp).graphicsLayer {
                alpha = progress
                scaleX = 0.5f + 0.5f * progress
                scaleY = scaleX
                rotationZ = -60f * (1f - progress)
            },
        )
    }
}
