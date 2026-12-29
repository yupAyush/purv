package dev.purv.recording

import android.Manifest
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.view.View
import android.widget.RemoteViews
import dagger.hilt.android.AndroidEntryPoint
import dev.purv.MainActivity
import dev.purv.R
import javax.inject.Inject

@AndroidEntryPoint
class RecordingWidget : AppWidgetProvider() {
    @Inject lateinit var controller: RecordingController

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        refresh(context, controller)
    }

    companion object {
        fun refresh(context: Context, controller: RecordingController) {
            try {
                render(context, controller)
            } catch (failure: RuntimeException) {
                android.util.Log.w("Purv", "Widget update failed", failure)
            }
        }

        private fun render(context: Context, controller: RecordingController) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, RecordingWidget::class.java))
            if (ids.isEmpty()) return
            val busy = controller.busy.value
            val phase = controller.state.value
            val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            val open = PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java), flags)
            fun command(action: String): PendingIntent {
                val intent = Intent(context, AudioRecordingService::class.java).setAction(action)
                return if (action == START) PendingIntent.getForegroundService(context, 0, intent, flags)
                    else PendingIntent.getService(context, 0, intent, flags)
            }
            val ready = context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED && controller.visible()
            val views = RemoteViews(context.packageName, R.layout.recording_widget)
            views.setTextViewText(R.id.status, when {
                !busy -> "Purv"
                phase == RecordingState.INTERRUPTED -> "Paused"
                phase == RecordingState.RECORDING -> "Recording"
                else -> "Purv"
            })
            views.setOnClickPendingIntent(R.id.status, open)
            views.setViewVisibility(R.id.save_audio, if (busy) View.VISIBLE else View.GONE)
            views.setOnClickPendingIntent(R.id.save_audio, command(SAVE))
            views.setTextViewText(R.id.control, if (busy) "Stop" else if (ready) "Record" else "Set up")
            views.setOnClickPendingIntent(R.id.control,
                if (busy) command(STOP) else if (ready) command(START) else open)
            manager.updateAppWidget(ids, views)
        }
    }
}
