package dev.purv.recording

import android.app.*
import android.content.Context
import android.content.Intent
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import javax.inject.Inject
import javax.inject.Singleton

const val CHANNEL = "microphone"
const val START = "dev.purv.START"
const val SAVE = "dev.purv.SAVE"
const val STOP = "dev.purv.STOP"

@Singleton
class RecordingController @Inject constructor(@ApplicationContext private val app: Context,
                                              engine: AudioCaptureEngine) {
    val state = engine.state
    val busy = MutableStateFlow(false)
    val message = MutableStateFlow("Ready")
    val minutes = MutableStateFlow(15)
    fun visible(): Boolean {
        val manager = checkNotNull(app.getSystemService(NotificationManager::class.java))
        if (manager.getNotificationChannel(CHANNEL) == null) manager.createNotificationChannel(NotificationChannel(CHANNEL, "Recording", NotificationManager.IMPORTANCE_LOW))
        return manager.areNotificationsEnabled() &&
            (manager.getNotificationChannel(CHANNEL)?.importance ?: 0) > NotificationManager.IMPORTANCE_NONE
    }

    fun send(action: String) {
        val intent = Intent(app, AudioRecordingService::class.java).setAction(action)
        try {
            if (action == START) {
                if (!visible()) {
                    message.value = "Enable recording notifications in Settings first."
                    return
                }
                if (!busy.compareAndSet(false, true)) return
                message.value = "Starting…"
                app.startForegroundService(intent)
            } else app.startService(intent)
        } catch (_: RuntimeException) {
            if (action == START) busy.value = false
            message.value = "Couldn't send command. Check permissions and try again."
        }
    }
}
