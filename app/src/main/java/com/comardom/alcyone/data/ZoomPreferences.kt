package com.comardom.alcyone.data

import android.content.Context
import android.util.Log
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.io.IOException

private val Context.zoomDataStore by preferencesDataStore("zoom_preferences")
private val rememberKey = booleanPreferencesKey("remember_zoom")
private val scaleKey = floatPreferencesKey("zoom_scale")
private val sideKey = stringPreferencesKey("zoom_side")

internal data class ZoomPreferences(val enabled: Boolean, val scale: Float?, val side: String?)

internal class ZoomPreferencesStore(context: Context) {
    private val store = context.applicationContext.zoomDataStore

    val settings = store.data
        .catch { error ->
            if (error !is IOException) throw error
            Log.w("ZoomPreferences", "Could not read zoom preferences", error)
            emit(emptyPreferences())
        }
        .map { ZoomPreferences(it[rememberKey] == true, it[scaleKey], it[sideKey]) }

    fun setEnabled(enabled: Boolean, scale: Float, side: String) = write { prefs ->
        prefs[rememberKey] = enabled
        if (enabled) {
            prefs[scaleKey] = scale
            prefs[sideKey] = side
        } else {
            prefs.remove(scaleKey)
            prefs.remove(sideKey)
        }
    }

    fun savePosition(scale: Float, side: String) = write { prefs ->
        // 在事务内检查开关，关闭后旧手势的保存不能重新写入位置。
        if (prefs[rememberKey] == true) {
            prefs[scaleKey] = scale
            prefs[sideKey] = side
        }
    }

    private fun write(update: (MutablePreferences) -> Unit) {
        // Activity 旋转或离开时，已经开始的写入仍能完成。
        writeScope.launch {
            try {
                store.edit { update(it) }
            } catch (error: IOException) {
                Log.w("ZoomPreferences", "Could not save zoom preferences", error)
            }
        }
    }

    private companion object {
        val writeScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    }
}
