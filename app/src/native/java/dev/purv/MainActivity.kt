package dev.purv

import android.Manifest
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.*
import android.view.*
import android.widget.*
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.*
import androidx.media3.common.*
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import dagger.hilt.android.AndroidEntryPoint
import dev.purv.ai.*
import dev.purv.data.SavedRecordingEntity
import dev.purv.playback.RecordingSource
import dev.purv.preferences.*
import dev.purv.recording.*
import dev.purv.repository.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import javax.inject.Inject

@AndroidEntryPoint
@androidx.annotation.OptIn(UnstableApi::class)
class MainActivity : ComponentActivity() {
    @Inject lateinit var controller: RecordingController
    @Inject lateinit var settings: RecordingPreferences
    @Inject lateinit var library: SavedAudioRepository
    @Inject lateinit var transcripts: TranscriptionRepository
    @Inject lateinit var models: ModelDownloadManager

    private val ink = Color.rgb(24, 50, 47)
    private val teal = Color.rgb(0, 104, 89)
    private val mint = Color.rgb(214, 238, 226)
    private val paper = Color.rgb(245, 248, 244)
    private val query = MutableStateFlow("")
    private var player: ExoPlayer? = null
    private var pendingStart = false
    private lateinit var playing: Button
    private lateinit var speech: TextView
    private var inference: Job? = null

    private val permissions = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        pendingStart = it.values.all { granted -> granted }
        if (!pendingStart) controller.message.value = "Allow microphone and notifications in app settings."
        maybeStart()
    }

    private val picker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) task {
            val model = withContext(Dispatchers.IO) { models.install(uri) }
            toast("$model installed")
        }
    }

    private fun task(action: suspend () -> Unit) = lifecycleScope.launch {
        try {
            action()
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: UnsatisfiedLinkError) {
            toast("Offline speech is unavailable in this build.")
        } catch (_: Exception) {
            toast("Operation failed. Check storage, recording and model availability.")
        }
    }

    private fun toast(text: String) = Toast.makeText(this, text, Toast.LENGTH_LONG).show()
    private fun dp(n: Int) = (n * resources.displayMetrics.density).toInt()
    private fun surface(color: Int, radius: Int = 18) = GradientDrawable().apply {
        cornerRadius = dp(radius).toFloat()
        setColor(color)
    }
    private fun column() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    private fun actionRow() = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
    private fun LinearLayout.item(view: View, gap: Int = 8, weight: Float = 0f) {
        val params = LinearLayout.LayoutParams(if (weight == 0f) -1 else 0, -2, weight)
        params.setMargins(0, dp(gap), if (weight > 0) dp(5) else 0, 0)
        addView(view, params)
    }

    private fun label(value: String, size: Int = 16, bold: Boolean = false) = TextView(this).apply {
        text = value
        textSize = size.toFloat()
        setTextColor(ink)
        if (bold) setTypeface(typeface, Typeface.BOLD)
    }

    private fun button(value: String, primary: Boolean = false, action: () -> Unit) = Button(this).apply {
        text = value
        isAllCaps = false
        minWidth = 0
        minHeight = dp(50)
        setPadding(dp(6), dp(8), dp(6), dp(8))
        background = surface(if (primary) teal else mint, 14)
        setTextColor(if (primary) Color.WHITE else ink)
        setOnClickListener { action() }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val page = column().apply { setPadding(dp(20), dp(12), dp(20), dp(36)) }
        val scroll = ScrollView(this).apply {
            setBackgroundColor(paper)
            addView(page)
            setOnApplyWindowInsetsListener { v, insets ->
                val bars = androidx.core.view.WindowInsetsCompat.toWindowInsetsCompat(insets, v)
                    .getInsets(androidx.core.view.WindowInsetsCompat.Type.systemBars() or
                        androidx.core.view.WindowInsetsCompat.Type.displayCutout())
                v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
                insets
            }
        }
        setContentView(scroll)
        page.item(label("Purv", 36, true))
        page.item(label("Audio memory  /  On this device", 14), 0)
        val card = column().apply {
            background = surface(Color.WHITE, 24)
            setPadding(dp(18), dp(16), dp(18), dp(20))
        }
        page.item(card, 22)
        val state = label("Ready", 26, true)
        val message = label("", 15)
        val duration = button("Last 15 minutes") {
            val values = RetentionSettings.minutes
            AlertDialog.Builder(this).setTitle("Keep the last…")
                .setItems(values.map { "$it minutes" }.toTypedArray()) { _, index ->
                    task { settings.select(values[index]) }
                }.show()
        }
        val toggle = button("Start recording", true) {
            if (controller.busy.value) controller.send(STOP) else {
                stopPlayback()
                val required = mutableListOf(Manifest.permission.RECORD_AUDIO)
                if (Build.VERSION.SDK_INT >= 33) required.add(Manifest.permission.POST_NOTIFICATIONS)
                permissions.launch(required.toTypedArray())
            }
        }
        val save = button("Save last minutes", true) { controller.send(SAVE) }
        card.item(state, 0)
        card.item(message)
        card.item(duration, 16)
        card.item(save)
        card.item(toggle)
        card.item(label("Recording continues when locked. Stop clears unsaved audio.", 13), 12)
        page.item(label("Saved moments", 23, true), 24)
        val search = EditText(this).apply {
            hint = "Search dates and transcripts"
            setHintTextColor(Color.DKGRAY)
            setTextColor(ink)
            setSingleLine()
            doAfterTextChanged { query.value = it.toString() }
        }
        page.item(search)
        playing = button("Stop playback") { stopPlayback() }.apply { visibility = View.GONE }
        page.item(playing)
        speech = label("", 14).apply { visibility = View.GONE }
        page.item(speech)
        val list = column()
        page.item(list)
        page.item(button("Offline speech models") { modelMenu() }, 24)
        page.item(label("Audio stays private. Model downloads open in your browser.", 13))
        task {
            if (!withContext(Dispatchers.IO) { library.recover() }) toast("A previous save was incomplete.")
        }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    combine(controller.state, controller.busy, controller.message,
                        settings.minutes, controller.minutes) { phase, busy, note, selected, active ->
                        val minutes = if (busy) active else selected
                        state.text = when {
                            !busy -> "Ready"
                            phase == RecordingState.RECORDING -> "● Recording"
                            phase == RecordingState.STOPPING -> "Stopping…"
                            else -> "Preparing…"
                        }
                        message.text = note
                        duration.text = "Keep last $minutes minutes"
                        duration.isEnabled = !busy
                        toggle.text = if (busy) "Stop recording" else "Start recording"
                        save.text = "Save last $minutes minutes"
                        save.visibility = if (busy && phase == RecordingState.RECORDING) View.VISIBLE else View.GONE
                    }.collect()
                }
                launch {
                    query.flatMapLatest { library.search(it.trim()) }.collect { rows ->
                        list.removeAllViews()
                        if (rows.isEmpty()) list.item(label(if (query.value.isEmpty())
                            "Tap Save while recording to keep a moment." else "No matches."))
                        rows.forEach { list.item(recording(it), 12) }
                    }
                }
            }
        }
    }

    private fun recording(row: SavedRecordingEntity) = column().apply {
        background = surface(Color.WHITE)
        setPadding(dp(14), dp(12), dp(14), dp(14))
        item(label(row.title, 17, true), 0)
        val seconds = (row.endTime - row.startTime).coerceAtLeast(0L) / 1000
        item(label("${seconds / 60} min ${seconds % 60} sec", 14), 2)
        val actions = actionRow()
        actions.item(button("Play") { play(row) }, weight = 1f)
        actions.item(button("Text") { transcriptMenu(row.id) }, weight = 1f)
        actions.item(button("Delete") {
            AlertDialog.Builder(this@MainActivity).setTitle("Delete this moment?")
                .setMessage("Its transcript will also be deleted. Other saves are preserved.")
                .setNegativeButton("Cancel", null).setPositiveButton("Delete") { _, _ ->
                    stopPlayback()
                    inference?.cancel()
                    task { withContext(Dispatchers.IO) { library.delete(row.id) } }
                }.show()
        }, weight = 1f)
        item(actions)
    }

    private fun play(row: SavedRecordingEntity) {
        if (controller.busy.value) return toast("Stop capture before playback to avoid recording the speaker.")
        stopPlayback()
        val source = ProgressiveMediaSource.Factory(DataSource.Factory { RecordingSource(library, row.id) })
            .createMediaSource(MediaItem.fromUri("purv://local/${row.id}.wav"))
        playing.visibility = View.VISIBLE
        player = ExoPlayer.Builder(this).build().apply {
            setAudioAttributes(AudioAttributes.DEFAULT, true)
            setHandleAudioBecomingNoisy(true)
            addListener(object : Player.Listener {
                override fun onPlaybackStateChanged(playbackState: Int) {
                    if (playbackState == Player.STATE_ENDED) stopPlayback()
                }
                override fun onPlayerError(error: PlaybackException) {
                    toast("This recording could not be opened.")
                    stopPlayback()
                }
            })
            setMediaSource(source)
            prepare()
            play()
        }
    }

    private fun stopPlayback() {
        player?.release()
        player = null
        playing.visibility = View.GONE
    }

    private fun modelMenu() {
        AlertDialog.Builder(this).setTitle("Multilingual Whisper")
            .setItems(arrayOf("Download Tiny • 78 MB", "Download Base • 148 MB", "Import downloaded .bin")) { _, i ->
                if (i == 2) picker.launch(arrayOf("*/*"))
                else task { startActivity(Intent(Intent.ACTION_VIEW, Model.entries[i].url)) }
            }.show()
    }

    private fun showText(value: String?) {
        val body = label(value?.ifBlank { "No speech detected." } ?: "No transcript yet.")
        body.setPadding(dp(24), dp(16), dp(24), dp(16))
        body.setTextIsSelectable(true)
        AlertDialog.Builder(this).setTitle("Transcript").setView(ScrollView(this).apply { addView(body) })
            .setPositiveButton("Close", null).show()
    }

    private fun transcriptMenu(id: String) {
        AlertDialog.Builder(this).setTitle("Offline transcript")
            .setItems(arrayOf("Read transcript", "Transcribe with Tiny", "Transcribe with Base",
                "Download or import model", "Cancel transcription")) { _, i ->
                when (i) {
                    0 -> task { showText(withContext(Dispatchers.IO) { transcripts.latest(id) }) }
                    3 -> modelMenu()
                    4 -> inference?.cancel()
                    else -> {
                        if (inference?.isActive == true) return@setItems toast("Transcription already running.")
                        inference = task {
                            speech.text = "Transcribing on device…"
                            speech.visibility = View.VISIBLE
                            try {
                                val model = Model.entries[i - 1]
                                if (!withContext(Dispatchers.IO) { models.file(model).exists() }) modelMenu()
                                else showText(withContext(Dispatchers.IO) { transcripts.transcribe(id, model) })
                            } finally {
                                speech.visibility = View.GONE
                            }
                        }
                    }
                }
            }.show()
    }

    private fun maybeStart() {
        if (!pendingStart || !lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) return
        pendingStart = false
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED)
            controller.send(START)
    }

    override fun onResume() {
        super.onResume()
        window.decorView.post { maybeStart() }
    }

    override fun onStop() {
        pendingStart = false
        stopPlayback()
        super.onStop()
    }
}
