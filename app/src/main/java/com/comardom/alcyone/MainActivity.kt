package com.comardom.alcyone

import android.content.pm.ApplicationInfo
import android.os.Bundle
import android.os.SystemClock
import android.view.ViewTreeObserver
import androidx.lifecycle.lifecycleScope
import com.comardom.alcyone.calendar.dateKey
import com.comardom.alcyone.data.FreeBoardPreferences
import com.comardom.alcyone.data.TimetableStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import java.util.GregorianCalendar
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.core.view.WindowCompat
import com.comardom.alcyone.ui.BoardWallpaper
import com.comardom.alcyone.ui.DebugThemeButton
import com.comardom.alcyone.ui.LOCAL_WALLPAPER_DIR
import com.comardom.alcyone.ui.home.HomeScreen
import com.comardom.alcyone.ui.theme.AlcyoneTheme

private enum class DebugTheme(val label: String) {
    System("系统"),
    Light("浅色"),
    Dark("深色"),
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val app = applicationContext
        val store = FreeBoardPreferences(app)
        val board = lifecycleScope.async(Dispatchers.IO) { store.load() }
        val timetable = lifecycleScope.async(Dispatchers.IO) {
            TimetableStore(app, GregorianCalendar().dateKey())
        }
        enableEdgeToEdge()
        // Keep the starting window until the board can draw, with a bounded fallback.
        val root = window.decorView
        var ready = false
        val deadline = SystemClock.uptimeMillis() + 1000L
        root.viewTreeObserver.addOnPreDrawListener(object : ViewTreeObserver.OnPreDrawListener {
            override fun onPreDraw(): Boolean {
                if (!ready && SystemClock.uptimeMillis() < deadline) return false
                root.viewTreeObserver.removeOnPreDrawListener(this)
                return true
            }
        })
        val isDebuggable = (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
        val localFiles = if (isDebuggable) assets.list(LOCAL_WALLPAPER_DIR).orEmpty().toSet() else emptySet()
        val wallpapers = BoardWallpaper.entries.filter { it.isAvailable(localFiles) }
        val systemBars = WindowCompat.getInsetsController(window, window.decorView)
        setContent {
            var debugTheme by rememberSaveable { mutableStateOf(DebugTheme.System) }
            val systemDark = isSystemInDarkTheme()
            val dark = when (debugTheme) {
                DebugTheme.System -> systemDark
                DebugTheme.Light -> false
                DebugTheme.Dark -> true
            }
            // 从跟随系统开始时，第一下就能看到深浅变化。
            val nextTheme = when (debugTheme) {
                DebugTheme.System -> if (systemDark) DebugTheme.Light else DebugTheme.Dark
                DebugTheme.Light -> if (systemDark) DebugTheme.Dark else DebugTheme.System
                DebugTheme.Dark -> if (systemDark) DebugTheme.System else DebugTheme.Light
            }
            SideEffect {
                systemBars.isAppearanceLightStatusBars = !dark
                systemBars.isAppearanceLightNavigationBars = !dark
            }
            AlcyoneTheme(darkTheme = dark, dynamicColor = false) {
                HomeScreen(dark, wallpapers, isDebuggable, store, board, timetable, { ready = true }) {
                    if (isDebuggable) {
                        DebugThemeButton(
                            dark = dark,
                            currentMode = debugTheme.label,
                            actionLabel = if (nextTheme == DebugTheme.System) {
                                "恢复跟随系统"
                            } else {
                                "切换到${nextTheme.label}模式"
                            },
                            onClick = { debugTheme = nextTheme },
                        )
                    }
                }
            }
        }
    }
}
