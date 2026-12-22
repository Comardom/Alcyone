package com.comardom.alcyone.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

/** The same square glass panel and full-width action rows for application dialogs. */
@Composable
internal fun GlassDialog(
    onDismissRequest: () -> Unit,
    confirmButton: @Composable () -> Unit,
    title: @Composable (() -> Unit)? = null,
    text: @Composable (() -> Unit)? = null,
    dismissButton: @Composable (() -> Unit)? = null,
    contentPadding: androidx.compose.ui.unit.Dp = 16.dp,
) {
    val scheme = MaterialTheme.colorScheme
    Dialog(onDismissRequest = onDismissRequest,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        val window = (androidx.compose.ui.platform.LocalView.current.parent as?
            androidx.compose.ui.window.DialogWindowProvider)?.window
        DisposableEffect(window) {
            if (android.os.Build.VERSION.SDK_INT >= 31 && window != null) {
                window.addFlags(android.view.WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
                window.attributes = window.attributes.apply { blurBehindRadius = 28 }
            }
            onDispose { }
        }
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(
            scheme.surface.copy(alpha = .61f), scheme.surfaceVariant.copy(alpha = .79f),
            scheme.surface.copy(alpha = .65f)
        ))).safeDrawingPadding().imePadding(), contentAlignment = BiasAlignment(0f, .28f)) {
            Box(Modifier.matchParentSize().clickable(
                interactionSource = remember { MutableInteractionSource() }, indication = null,
                onClickLabel = "关闭弹窗", onClick = onDismissRequest))
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RectangleShape,
                color = scheme.surface.copy(alpha = .65f),
                contentColor = scheme.onSurface,
                border = androidx.compose.foundation.BorderStroke(0.5.dp, scheme.outline.copy(alpha = .55f)),
            ) {
                Column(Modifier.background(Brush.verticalGradient(listOf(
                    scheme.surfaceContainerHigh.copy(alpha = .42f), scheme.surface.copy(alpha = .1f),
                )))) {
                    if (title != null) Box(Modifier.fillMaxWidth().padding(16.dp)) {
                        ProvideTextStyle(MaterialTheme.typography.titleLarge, title)
                    }
                    if (text != null) Box(Modifier.weight(1f, fill = false).fillMaxWidth().padding(horizontal = contentPadding, vertical = 8.dp)) {
                        CompositionLocalProvider(LocalContentColor provides scheme.onSurface) {
                            ProvideTextStyle(MaterialTheme.typography.bodyMedium, text)
                        }
                    }
                    HorizontalDivider(color = scheme.outline.copy(alpha = .3f))
                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center, propagateMinConstraints = true) {
                        confirmButton()
                    }
                    if (dismissButton != null) {
                        HorizontalDivider(color = scheme.outline.copy(alpha = .2f))
                        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center, propagateMinConstraints = true) {
                            dismissButton()
                        }
                    }
                }
            }
        }
    }
}
