package dev.purv.repository

import dev.purv.ai.*
import dev.purv.data.*
import dev.purv.storage.CHUNK
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class TranscriptionRepository @Inject constructor(
    private val models: ModelDownloadManager,
    private val db: PurvDatabase,
    private val library: SavedAudioRepository
) {
    private val gate = Mutex()
    fun latest(id: String) = db.transcripts().latest(id)?.text

    suspend fun transcribe(
        id: String, model: Model, report: (Int) -> Unit = {}
    ): String = gate.withLock {
        val result = StringBuilder()
        val block = ShortArray(CHUNK)
        var used = 0
        val parts = library.slices(id)
        val total = parts.sumOf { it.untilSample - it.fromSample }
        check(total > 0)
        var done = 0L
        try {
            WhisperCppEngine(models.file(model)).use { engine ->
                suspend fun processBlock() {
                    currentCoroutineContext().ensureActive()
                    report((done * 100 / total).toInt())
                    val text = engine.run(block, used) { percent ->
                        report(((done * 100 + used * percent.coerceIn(0, 100)) / total).toInt().coerceAtMost(99))
                    }
                    if (text.isNotBlank()) result.appendLine(text)
                    done += used
                    used = 0
                }
                for (part in parts) {
                    currentCoroutineContext().ensureActive()
                    val pcm = library.decode(part)
                    try {
                        var pos = part.fromSample
                        while (pos < part.untilSample) {
                            val n = minOf(CHUNK - used, part.untilSample - pos)
                            pcm.copyInto(block, used, pos, pos + n)
                            used += n
                            pos += n
                            if (used == CHUNK) processBlock()
                        }
                    } finally {
                        pcm.fill(0)
                    }
                }
                if (used > 0) processBlock()
            }
        } finally {
            block.fill(0)
        }
        currentCoroutineContext().ensureActive()
        val text = result.toString().trim()
        db.transcripts().put(TranscriptEntity(id, id, "auto", text, System.currentTimeMillis()))
        text
    }
}
