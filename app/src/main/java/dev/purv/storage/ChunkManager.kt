package dev.purv.storage

import dev.purv.data.*
import dev.purv.recording.SAMPLE_RATE
import java.text.DateFormat
import java.util.Date
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

const val CHUNK = SAMPLE_RATE * 30
fun uid() = UUID.randomUUID().toString()
private fun ms(samples: Long) = samples * 1000 / SAMPLE_RATE

class RetentionManager @Inject constructor() {
    fun cutoff(cursor: Long, minutes: Int) =
        (cursor - minutes * 60L * SAMPLE_RATE).coerceAtLeast(0L)
}

// All mutations share this singleton monitor. Call only from worker threads.
@Singleton
class ChunkManager @Inject constructor(
    private val db: PurvDatabase,
    private val storage: AudioStorageManager
) {
    private val chunks get() = db.chunks()
    private val saved get() = db.saved()
    private var active = false
    private var initialized = false

    @Synchronized fun recover(): Boolean {
        if (active || initialized) return true
        var complete = true
        for (c in chunks.rows(Status.WRITING)) {
            val size = storage.finalizedSize(c)
            if (size > 0) {
                try {
                    storage.read(c).fill(0)
                    chunks.update(c.copy(sizeBytes = size, status = Status.TEMPORARY))
                    continue
                } catch (_: javax.crypto.AEADBadTagException) {
                    // Unauthenticated data must never become playable.
                }
            }
            chunks.update(c.copy(status = Status.DELETING))
        }
        for (save in saved.pending()) {
            db.runInTransaction {
                if (!commit(save)) complete = false
            }
        }
        clean(Long.MAX_VALUE)
        initialized = true
        return complete
    }

    @Synchronized fun begin() {
        check(!active)
        initialized = false
        check(recover()) { "Incomplete save" }
        storage.checkSpace()
        active = true
    }

    @Synchronized fun end() {
        active = false
        initialized = false
        check(recover())
    }

    @Synchronized fun delete(id: String) {
        db.runInTransaction {
            saved.delete(id)
            chunks.claim(-1)
        }
        clean(-1)
    }

    @Synchronized fun clean(cutoff: Long) {
        chunks.claim(cutoff)
        for (c in chunks.rows(Status.DELETING)) {
            storage.destroy(c)
            chunks.update(c.copy(status = Status.DELETED))
        }
        chunks.prune()
    }

    @Synchronized fun seal(session: String, epoch: Long, first: Long, pcm: ShortArray,
                            count: Int, save: PendingSave?, cutoff: Long) {
        check(active)
        val id = uid()
        val row = if (count > 0) AudioChunkEntity(
            id, "$id.gcm", epoch + ms(first), epoch + ms(first + count),
            ms(count.toLong()), 0, Status.WRITING, "AES256-GCM-v1/iv12",
            session, first, count
        ) else null
        if (row != null) {
            try {
                storage.checkSpace()
            } catch (_: java.io.IOException) {
                clean(cutoff)
                storage.checkSpace()
            }
        }
        db.runInTransaction {
            if (save != null) saved.prepare(save)
            if (row != null) chunks.insert(row)
        }
        val size = if (row == null) 0L else storage.write(row, pcm)
        db.runInTransaction {
            if (row != null) chunks.update(row.copy(status = Status.TEMPORARY, sizeBytes = size))
            if (save != null) check(commit(save))
        }
        clean(cutoff)
    }

    private fun commit(request: PendingSave): Boolean {
        val parts = chunks.overlapping(request.sessionId, request.firstSample, request.untilSample)
        saved.finish(request.id)
        val last = parts.lastOrNull() ?: return false
        if (last.firstSample + last.sampleCount != request.untilSample) return false
        val first = parts.first()
        val begin = maxOf(request.firstSample, first.firstSample)
        val start = first.startTime + ms(begin - first.firstSample)
        val title = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.MEDIUM).format(Date(start))
        saved.insert(SavedRecordingEntity(request.id, title, start, last.endTime, request.requestedAt))
        parts.forEachIndexed { index, c ->
            if (c.status != Status.SAVED) chunks.update(c.copy(status = Status.SAVED))
            saved.link(RecordingChunk(request.id, index, c.id,
                maxOf(0L, begin - c.firstSample).toInt(),
                minOf(c.sampleCount.toLong(), request.untilSample - c.firstSample).toInt()))
        }
        return true
    }
}
