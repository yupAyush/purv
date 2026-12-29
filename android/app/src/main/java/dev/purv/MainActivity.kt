package dev.purv

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.media3.common.*
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import dagger.hilt.android.AndroidEntryPoint
import dev.purv.ai.*
import dev.purv.playback.RecordingSource
import dev.purv.preferences.*
import dev.purv.recording.*
import dev.purv.repository.*
import io.flutter.embedding.android.FlutterFragmentActivity
import io.flutter.embedding.engine.FlutterEngine
import io.flutter.plugin.common.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import javax.inject.Inject

@AndroidEntryPoint
@androidx.annotation.OptIn(UnstableApi::class)
class MainActivity : FlutterFragmentActivity(), EventChannel.StreamHandler {
    @Inject lateinit var controller: RecordingController
    @Inject lateinit var settings: RecordingPreferences
    @Inject lateinit var library: SavedAudioRepository
    @Inject lateinit var transcripts: TranscriptionRepository
    @Inject lateinit var models: ModelDownloadManager

    private lateinit var commands: MethodChannel
    private lateinit var events: EventChannel
    private var sink: EventChannel.EventSink? = null
    private var observer: Job? = null
    private var inference: Job? = null
    private var player: ExoPlayer? = null
    private val query = MutableStateFlow("")
    private val playing = MutableStateFlow(false)
    private val transcription = MutableStateFlow<String?>(null)
    private var pendingStart = false
    private var requesting = false

    private val permissions = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        requesting = false
        pendingStart = it.values.all { granted -> granted }
        if (!pendingStart) controller.message.value = "Allow microphone and notifications in app settings."
        maybeStart()
    }

    private val picker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) lifecycleScope.launch {
            try {
                val model = withContext(Dispatchers.IO) { models.install(uri) }
                notice("$model installed")
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                notice("Import failed. Choose a verified multilingual Tiny or Base file.")
            }
        }
    }

    override fun configureFlutterEngine(flutterEngine: FlutterEngine) {
        super.configureFlutterEngine(flutterEngine)
        val messenger = flutterEngine.dartExecutor.binaryMessenger
        commands = MethodChannel(messenger, "dev.purv/commands")
        events = EventChannel(messenger, "dev.purv/events")
        commands.setMethodCallHandler(::handle)
        events.setStreamHandler(this)
    }

    override fun cleanUpFlutterEngine(flutterEngine: FlutterEngine) {
        onCancel(null)
        commands.setMethodCallHandler(null)
        events.setStreamHandler(null)
        super.cleanUpFlutterEngine(flutterEngine)
    }

    private fun notice(message: String) {
        sink?.success(mapOf("notice" to message))
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    override fun onListen(arguments: Any?, output: EventChannel.EventSink) {
        observer?.cancel()
        sink = output
        observer = lifecycleScope.launch {
            try {
                if (!withContext(Dispatchers.IO) { library.recover() }) notice("A previous save was incomplete.")
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                notice("Storage recovery failed. Check available space.")
            }
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    combine(controller.state, controller.busy, controller.message,
                        settings.minutes, controller.minutes) { phase, busy, note, selected, active ->
                        mapOf("phase" to phase.name, "busy" to busy, "message" to note,
                            "minutes" to if (busy) active else selected, "windows" to RetentionSettings.minutes)
                    }.collect { output.success(it) }
                }
                launch {
                    query.flatMapLatest { library.search(it.trim()) }.collect { rows ->
                        output.success(mapOf("rows" to rows.map {
                            mapOf("id" to it.id, "title" to it.title,
                                "seconds" to (it.endTime - it.startTime).coerceAtLeast(0L) / 1000)
                        }))
                    }
                }
                launch { playing.collect { output.success(mapOf("playing" to it)) } }
                launch {
                    transcription.collect { status ->
                        output.success(mapOf("transcribing" to (status != null), "speechStatus" to status))
                    }
                }
            }
        }
    }

    override fun onCancel(arguments: Any?) {
        observer?.cancel()
        observer = null
        sink = null
    }

    private fun handle(call: MethodCall, result: MethodChannel.Result) {
        lifecycleScope.launch {
            try {
                val id = call.argument<String>("id").orEmpty()
                fun model() = Model.valueOf(requireNotNull(call.argument<String>("model")))
                var response: Any? = null
                when (call.method) {
                    "start" -> {
                        check(lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
                        if (!requesting && !controller.busy.value) {
                            stopPlayback()
                            val required = mutableListOf(Manifest.permission.RECORD_AUDIO)
                            if (Build.VERSION.SDK_INT >= 33) required.add(Manifest.permission.POST_NOTIFICATIONS)
                            requesting = true
                            permissions.launch(required.toTypedArray())
                        }
                    }
                    "save" -> if (controller.busy.value) controller.send(SAVE)
                    "stop" -> if (controller.busy.value) controller.send(STOP)
                    "select" -> {
                        check(!controller.busy.value)
                        settings.select(requireNotNull(call.argument<Int>("minutes")))
                    }
                    "search" -> query.value = call.argument<String>("term").orEmpty()
                    "play" -> if (controller.busy.value) notice("Stop recording before playback.") else playMoment(id)
                    "stopPlayback" -> stopPlayback()
                    "delete" -> {
                        stopPlayback()
                        inference?.cancel()
                        withContext(Dispatchers.IO) { library.delete(id) }
                    }
                    "read" -> response = withContext(Dispatchers.IO) { transcripts.latest(id) }
                    "download" -> startActivity(Intent(Intent.ACTION_VIEW, model().url))
                    "import" -> picker.launch(arrayOf("*/*"))
                    "cancel" -> inference?.cancel()
                    "transcribe" -> {
                        if (inference != null) {
                            result.error("busy", "Transcription already running.", null)
                            return@launch
                        }
                        val selected = model()
                        stopPlayback()
                        inference = currentCoroutineContext().job
                        transcription.value = "Loading $selected"
                        try {
                            if (!withContext(Dispatchers.IO) { models.file(selected).isFile }) {
                                result.error("model", "Download and import $selected first.", null)
                                return@launch
                            }
                            response = withContext(Dispatchers.IO) {
                                val start = android.os.SystemClock.elapsedRealtime()
                                transcripts.transcribe(id, selected) { percent ->
                                    val seconds = (android.os.SystemClock.elapsedRealtime() - start) / 1000
                                    transcription.value = "Transcribing $percent% · ${seconds}s"
                                }
                            }
                        } catch (_: java.util.concurrent.TimeoutException) {
                            result.error("timeout", "Transcription timed out. Try Tiny or a shorter recording.", null)
                            return@launch
                        } finally {
                            inference = null
                            transcription.value = null
                        }
                    }
                    else -> {
                        result.notImplemented()
                        return@launch
                    }
                }
                result.success(response)
            } catch (cancel: CancellationException) {
                result.error("cancelled", "Cancelled", null)
                throw cancel
            } catch (_: UnsatisfiedLinkError) {
                result.error("native", "Offline speech is unavailable in this build.", null)
            } catch (_: Exception) {
                if (call.method == "start") requesting = false
                val message = if (call.method == "transcribe")
                    "Could not transcribe this recording. Check playback and reimport the model."
                else "Check permissions, storage and recording availability."
                result.error("failed", message, null)
            }
        }
    }

    private fun playMoment(id: String) {
        stopPlayback()
        val source = ProgressiveMediaSource.Factory(DataSource.Factory { RecordingSource(library, id) })
            .createMediaSource(MediaItem.fromUri("purv://local/$id.wav"))
        player = ExoPlayer.Builder(this).build().apply {
            setAudioAttributes(AudioAttributes.DEFAULT, true)
            setHandleAudioBecomingNoisy(true)
            addListener(object : Player.Listener {
                override fun onPlaybackStateChanged(playbackState: Int) {
                    if (playbackState == Player.STATE_ENDED) stopPlayback()
                }
                override fun onPlayerError(error: PlaybackException) {
                    notice("This recording could not be opened.")
                    stopPlayback()
                }
            })
            setMediaSource(source)
            prepare()
            play()
        }
        playing.value = true
    }

    private fun stopPlayback() {
        player?.release()
        player = null
        playing.value = false
    }

    private fun maybeStart() {
        if (!pendingStart || !lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) return
        pendingStart = false
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED)
            controller.send(START)
    }

    override fun onResume() {
        super.onResume()
        RecordingWidget.refresh(this, controller)
        window.decorView.post { maybeStart() }
    }

    override fun onStop() {
        pendingStart = false
        stopPlayback()
        super.onStop()
    }
}
