package dev.purv

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.purv.ai.*
import dev.purv.data.*
import dev.purv.storage.*
import java.io.File
import java.io.RandomAccessFile
import java.util.concurrent.Executors
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class StorageTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val db = Room.inMemoryDatabaseBuilder(context, PurvDatabase::class.java).build()
    private val storage = AudioStorageManager(context)
    private val manager = ChunkManager(db, storage)
    private val session = uid()
    private val pcm = ShortArray(CHUNK) { (12000 * kotlin.math.sin(it * 0.1)).toInt().toShort() }

    private fun request(end: Long) = PendingSave(uid(), session, 0, end, 50000)
    private fun writing() = uid().let { id ->
        AudioChunkEntity(id, "$id.gcm", 0, 1000, 1000, 0, Status.WRITING,
            "AES256-GCM-v1/iv12", session, 0, 16000)
    }

    @After fun close() {
        db.chunks().rows(Status.SAVED).forEach { storage.destroy(it.copy(status = Status.DELETING)) }
        db.close()
    }

    @Test fun rotationAndConcurrentCleanup() {
        manager.begin()
        manager.seal(session, 0, 0, pcm, CHUNK, null, 0)
        val end = CHUNK.toLong()
        val first = request(end)
        val second = request(end + 320)
        val worker = Executors.newSingleThreadExecutor()
        try {
            val cleanup = worker.submit { repeat(5) { manager.clean(0) } }
            manager.seal(session, 0, end, pcm, 0, first, 0)
            manager.seal(session, 0, end, pcm, 320, second, 0)
            cleanup.get()
        } finally { worker.shutdownNow() }
        manager.end()
        manager.delete(first.id)
        val parts = db.saved().slices(second.id)
        assertEquals(2, parts.size)
        assertEquals(CHUNK, storage.read(parts[0].chunk).size)
        assertEquals(320, storage.read(parts[1].chunk).size)
        manager.delete(second.id)
        assertTrue(db.chunks().rows(Status.SAVED).isEmpty())
        assertEquals(0L, storage.finalizedSize(parts[0].chunk))
    }

    @Test fun interruptedWriteAndQuota() {
        assertFalse(storage.enoughSpace(10, Long.MAX_VALUE))
        assertFalse(storage.enoughSpace(Long.MAX_VALUE, 0))
        assertTrue(storage.enoughSpace(Long.MAX_VALUE, Long.MAX_VALUE))
        val c = writing()
        db.chunks().insert(c)
        db.saved().prepare(request(16000))
        assertFalse(manager.recover())
        assertTrue(db.saved().pending().isEmpty())
        assertTrue(db.chunks().rows(Status.WRITING).isEmpty())
    }

    @Test fun replayAndAuthentication() {
        val c = writing()
        val save = request(16000)
        db.chunks().insert(c)
        db.saved().prepare(save)
        storage.write(c, pcm)
        assertTrue(manager.recover())
        assertTrue(ChunkManager(db, storage).recover())
        assertEquals(1, db.saved().slices(save.id).size)
        val file = File(context.noBackupFilesDir, "chunks/${c.filePath}")
        RandomAccessFile(file, "rw").use {
            val b = it.read()
            it.seek(0)
            it.write(b xor 1)
        }
        assertTrue(runCatching { storage.read(c) }.isFailure)
        manager.delete(save.id)
    }

    @Test fun missingModel() {
        val absent = File(context.cacheDir, uid())
        assertTrue(runCatching { WhisperCppEngine(absent) }.exceptionOrNull() is IllegalStateException)
    }
}
