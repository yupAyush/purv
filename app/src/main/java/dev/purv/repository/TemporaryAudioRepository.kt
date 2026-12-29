package dev.purv.repository

import dev.purv.data.PendingSave
import dev.purv.recording.*
import dev.purv.storage.*
import kotlinx.coroutines.*
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.TimeUnit
import javax.inject.Inject

private class Frame {
    val samples = ShortArray(320)
    var count = 0
}
private object Save

class TemporaryAudioRepository @Inject constructor(
    private val chunks: ChunkManager,
    private val retention: RetentionManager,
    private val engine: AudioCaptureEngine
) {
    private val queue = ArrayBlockingQueue<Any>(512)
    private val pool = ArrayBlockingQueue<Frame>(500).apply { repeat(500) { add(Frame()) } }
    @Volatile private var stopping = false
    @Volatile private var capture: Job? = null
    @Synchronized fun save() = !stopping && queue.offer(Save)
    @Synchronized fun stop() {
        stopping = true
        capture?.cancel()
    }

    suspend fun record(minutes: Int, onSaved: (Boolean) -> Unit) = withContext(Dispatchers.IO) {
        val pcm = ShortArray(CHUNK)
        val id = uid()
        chunks.begin()
        try {
            if (stopping) return@withContext
            coroutineScope {
                var epoch = 0L
                val reader = launch(start = CoroutineStart.LAZY) {
                    engine.capture { data, n ->
                        val frame = checkNotNull(pool.poll()) { "Encoder backlog" }
                        data.copyInto(frame.samples, endIndex = n)
                        frame.count = n
                        check(queue.offer(frame))
                    }
                }
                capture = reader
                if (stopping) reader.cancel() else reader.start()
                var first = 0L
                var used = 0
                var nextCleanup = SAMPLE_RATE * 5L
                fun flush(save: Boolean) {
                    val end = first + used
                    val start = retention.cutoff(end, minutes)
                    val request = if (save) PendingSave(uid(), id, start, end, System.currentTimeMillis()) else null
                    chunks.seal(id, epoch, first, pcm, used, request, start)
                    pcm.fill(0, 0, used)
                    first = end
                    used = 0
                    if (save) onSaved(true)
                }
                try {
                    while (isActive && (reader.isActive || queue.contains(Save))) {
                        when (val event = queue.poll(100, TimeUnit.MILLISECONDS)) {
                            Save -> if (first + used > 0) flush(true) else onSaved(false)
                            is Frame -> {
                                if (epoch == 0L) epoch = System.currentTimeMillis() - event.count * 1000L / SAMPLE_RATE
                                var pos = 0
                                while (pos < event.count) {
                                    val n = minOf(CHUNK - used, event.count - pos)
                                    event.samples.copyInto(pcm, used, pos, pos + n)
                                    used += n
                                    pos += n
                                    if (used == CHUNK) flush(false)
                                }
                                event.samples.fill(0)
                                pool.add(event)
                                if (first + used >= nextCleanup) {
                                    chunks.clean(retention.cutoff(first + used, minutes))
                                    nextCleanup = first + used + SAMPLE_RATE * 5L
                                }
                            }
                        }
                    }
                } finally {
                    reader.cancel()
                }
            }
        } finally {
            pcm.fill(0)
            capture = null
            queue.forEach { if (it is Frame) it.samples.fill(0) }
            queue.clear()
            chunks.end()
        }
    }
}
