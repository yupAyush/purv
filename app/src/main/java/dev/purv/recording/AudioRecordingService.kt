package dev.purv.recording

import android.Manifest
import android.app.*
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.PowerManager
import android.util.Log
import dagger.hilt.android.AndroidEntryPoint
import dev.purv.MainActivity
import dev.purv.preferences.RecordingPreferences
import dev.purv.repository.TemporaryAudioRepository
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import javax.inject.Inject
import javax.inject.Provider

@AndroidEntryPoint
class AudioRecordingService : Service() {
    @Inject lateinit var controller: RecordingController
    @Inject lateinit var repository: Provider<TemporaryAudioRepository>
    @Inject lateinit var preferences: RecordingPreferences
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var current: TemporaryAudioRepository? = null
    private var job: Job? = null
    private var wake: PowerManager.WakeLock? = null
    private val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT

    override fun onBind(intent: Intent?): android.os.IBinder? = null

    private fun notification(text: String): Notification {
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), flags)
        fun command(action: String) = PendingIntent.getService(this, 0,
            Intent(this, AudioRecordingService::class.java).setAction(action), flags)
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle(if (controller.state.value == RecordingState.INTERRUPTED)
                "Purv • Paused" else "Purv • Microphone active")
            .setContentText(text).setContentIntent(open)
            .setOnlyAlertOnce(true).setOngoing(true)
            .addAction(Notification.Action.Builder(null, "Save", command(SAVE)).build())
            .addAction(Notification.Action.Builder(null, "Open", open).build())
            .addAction(Notification.Action.Builder(null, "Stop", command(STOP)).build())
            .apply {
                if (android.os.Build.VERSION.SDK_INT >= 31)
                    setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
            }.build()
    }

    private fun announce(text: String) {
        controller.message.value = text
        if (current != null && controller.visible()) {
            checkNotNull(getSystemService(NotificationManager::class.java)).notify(10, notification(text))
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            START -> if (job == null) startSession()
            STOP -> {
                controller.message.value = "Stopping…"
                current?.stop()
            }
            SAVE -> if (current?.save() == false) controller.message.value = "Save unavailable"
        }
        if (job == null) stopSelfResult(startId)
        return START_NOT_STICKY
    }

    private fun startSession() {
        try {
            check(checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED)
            check(controller.visible())
            startForeground(10, notification("Preparing microphone…"), ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
            wake = checkNotNull(getSystemService(PowerManager::class.java))
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Purv:Capture")
            wake?.acquire()
            val repo = repository.get()
            current = repo
            controller.busy.value = true
            job = scope.launch(start = CoroutineStart.LAZY) {
                var outcome = "Stopped • Temporary audio cleared"
                try {
                    val minutes = preferences.minutes.first()
                    controller.minutes.value = minutes
                    announce("Rolling window • $minutes minutes")
                    coroutineScope {
                        val status = launch {
                            var paused = false
                            controller.state.collect { phase ->
                                RecordingWidget.refresh(this@AudioRecordingService, controller)
                                if (phase == RecordingState.INTERRUPTED) {
                                    paused = true
                                    announce("Waiting for microphone • Will resume automatically")
                                } else if (paused && phase == RecordingState.RECORDING) {
                                    paused = false
                                    announce("Rolling window • $minutes minutes")
                                }
                            }
                        }
                        val monitor = launch {
                            val manager = checkNotNull(getSystemService(NotificationManager::class.java))
                            val deadline = android.os.SystemClock.elapsedRealtime() + 15000
                            while (isActive) {
                                delay(2000)
                                check(controller.visible())
                                if (android.os.SystemClock.elapsedRealtime() > deadline)
                                    check(manager.activeNotifications.any { it.id == 10 })
                            }
                        }
                        try {
                            repo.record(minutes) { ok ->
                                launch {
                                    announce(when {
                                        !ok -> "Waiting for audio"
                                        controller.state.value == RecordingState.INTERRUPTED -> "Saved locally • Paused"
                                        else -> "Saved locally • Still recording"
                                    })
                                }
                            }
                        } finally {
                            monitor.cancel()
                            status.cancel()
                        }
                    }
                } catch (cancel: CancellationException) {
                    outcome = "Recording ended"
                    throw cancel
                } catch (_: UnsatisfiedLinkError) {
                    outcome = "Audio codec unavailable on this device."
                } catch (failure: Exception) {
                    Log.w("Purv", "Session ended: ${failure.javaClass.simpleName}")
                    outcome = "Capture interrupted. Check microphone, notifications and storage."
                } finally {
                    controller.message.value = outcome
                    finishSession()
                }
            }
            job?.start()
        } catch (_: Exception) {
            controller.message.value = "Recording unavailable. Check microphone and notifications."
            finishSession()
        }
    }

    private fun finishSession() {
        current = null
        job = null
        wake?.let { if (it.isHeld) it.release() }
        wake = null
        stopForeground(STOP_FOREGROUND_REMOVE)
        controller.busy.value = false
        RecordingWidget.refresh(this@AudioRecordingService, controller)
        stopSelf()
    }

    override fun onDestroy() {
        current?.stop()
        scope.cancel()
        wake?.let { if (it.isHeld) it.release() }
        wake = null
        super.onDestroy()
    }
}
