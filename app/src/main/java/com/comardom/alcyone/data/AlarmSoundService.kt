package com.comardom.alcyone.data

import android.Manifest
import android.app.Notification
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.util.Log
import androidx.core.content.ContextCompat

/** Only alive while ringing. Overlapping alarms share audio but have separate stop actions. */
class AlarmSoundService : Service() {
    private data class Ring(val time: Long, val notification: Notification, val id: Int)

    private val ringing = linkedMapOf<String, Ring>()
    private var player: MediaPlayer? = null
    private val timeout = Handler(Looper.getMainLooper())
    private val manager by lazy { getSystemService(NotificationManager::class.java)!! }
    private var nextId = 100
    private var foregroundId = 0

    override fun onBind(intent: Intent?) = null

    override fun onCreate() {
        super.onCreate()
        active = this
    }

    @Suppress("DEPRECATION")
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            stopSelf()
            return START_NOT_STICKY
        }
        val key = requireNotNull(intent?.getStringExtra("key"))
        val at = intent.getLongExtra("time", 0)
        val alert = requireNotNull(intent.getParcelableExtra<Notification>("alert"))
        val id = ringing[key]?.id ?: nextId++
        ringing[key] = Ring(at, alert, id)
        if (foregroundId == 0 || foregroundId == id) {
            foregroundId = id
            startForeground(id, alert)
        } else {
            manager.notify(id, alert)
        }
        if (player == null) playAlarm()
        timeout.postDelayed({ stopRing(key, at) }, 55_000L)
        return START_NOT_STICKY
    }

    private fun playAlarm() {
        val audio = MediaPlayer()
        player = audio
        try {
            audio.setAudioAttributes(AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ALARM)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
            audio.setWakeMode(this, PowerManager.PARTIAL_WAKE_LOCK)
            val type = if (RingtoneManager.getActualDefaultRingtoneUri(this, RingtoneManager.TYPE_ALARM) != null)
                RingtoneManager.TYPE_ALARM else RingtoneManager.TYPE_RINGTONE
            audio.setDataSource(this, RingtoneManager.getDefaultUri(type))
            audio.isLooping = true
            audio.setOnPreparedListener { if (player === it) it.start() }
            audio.setOnErrorListener { _, what, extra ->
                Log.e("AlarmSound", "Playback failed ($what, $extra)")
                stopAudio()
                true
            }
            audio.prepareAsync()
        } catch (e: Exception) {
            Log.e("AlarmSound", "Cannot play default alarm", e)
            stopAudio()
        }
    }

    private fun stopAudio() {
        player?.release()
        player = null
    }

    private fun stopRing(key: String, at: Long?) {
        val ring = ringing[key] ?: return
        if (at != null && at != ring.time) return
        ringing.remove(key)
        if (ring.id == foregroundId) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            foregroundId = 0
            ringing.values.firstOrNull()?.let {
                foregroundId = it.id
                startForeground(it.id, it.notification)
            }
        } else manager.cancel(ring.id)
        if (ringing.isEmpty()) {
            stopAudio()
            stopSelf()
        }
    }

    override fun onDestroy() {
        if (active === this) active = null
        timeout.removeCallbacksAndMessages(null)
        stopAudio()
        ringing.values.forEach { manager.cancel(it.id) }
        super.onDestroy()
    }

    internal companion object {
        private var active: AlarmSoundService? = null

        fun ring(context: Context, key: String, time: Long, alert: Notification) {
            ContextCompat.startForegroundService(context, Intent(context, AlarmSoundService::class.java)
                .putExtra("key", key).putExtra("time", time).putExtra("alert", alert))
        }

        fun silence(key: String, time: Long? = null) {
            Handler(Looper.getMainLooper()).post { active?.stopRing(key, time) }
        }
    }
}
