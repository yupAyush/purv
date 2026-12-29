package dev.purv.recording

import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test

class AudioCaptureEngineTest {
    private class Input(vararg val reads: Int) : AudioInput {
        var closed = false
        var index = 0
        override fun start() = Unit
        override fun read(buffer: ShortArray): Int {
            buffer[0] = 42
            val count = reads.getOrNull(index++) ?: 0
            if (count == -99) throw MicrophoneBusy()
            return count
        }
        override fun close() {
            check(!closed)
            closed = true
        }
    }

    @Test fun transitions() {
        val edges = mapOf(
            "IDLE" to listOf("STARTING"),
            "STARTING" to listOf("RECORDING", "INTERRUPTED", "STOPPING"),
            "RECORDING" to listOf("INTERRUPTED", "STOPPING"),
            "INTERRUPTED" to listOf("RECORDING", "STOPPING"),
            "STOPPING" to listOf("STOPPED"),
            "STOPPED" to listOf("STARTING")
        )
        for (a in RecordingState.entries) for (b in RecordingState.entries) {
            assertEquals(b.name in edges.getValue(a.name), a.permits(b))
        }
    }

    @Test fun partialReadsReuseAndClearBuffer() = runBlocking {
        val input = Input(1, 320, -6)
        val engine = AudioCaptureEngine({ input }, Dispatchers.Unconfined)
        var borrowed: ShortArray? = null
        val counts = mutableListOf<Int>()
        val failure = runCatching {
            engine.capture { pcm, count ->
                assertEquals(RecordingState.RECORDING, engine.state.value)
                if (borrowed != null) assertSame(borrowed, pcm)
                borrowed = pcm
                counts.add(count)
            }
        }.exceptionOrNull()
        assertTrue(failure is IllegalStateException)
        assertEquals(listOf(1, 320), counts)
        assertTrue(borrowed!!.all { it == 0.toShort() })
        assertTrue(input.closed)
        assertEquals(RecordingState.STOPPED, engine.state.value)
    }

    @Test fun cancellationAndExclusiveOwnership() = runBlocking {
        val input = Input(2)
        val engine = AudioCaptureEngine({ input }, Dispatchers.Unconfined)
        val job = launch(start = CoroutineStart.UNDISPATCHED) { engine.capture { _, _ -> } }
        try {
            assertTrue(runCatching { engine.capture { _, _ -> } }.exceptionOrNull() is IllegalStateException)
        } finally {
            job.cancelAndJoin()
        }
        assertTrue(input.closed)
        assertEquals(RecordingState.STOPPED, engine.state.value)
    }

    @Test fun callReleasesMicrophoneAndResumesSameSession() = runBlocking {
        val before = Input(1, -99)
        val after = Input(2)
        var opens = 0
        val engine = AudioCaptureEngine({ if (++opens == 1) before else after }, Dispatchers.Unconfined)
        val counts = mutableListOf<Int>()
        val job = launch(start = CoroutineStart.UNDISPATCHED) {
            engine.capture { _, n -> counts.add(n) }
        }
        try {
            assertTrue(before.closed)
            assertEquals(RecordingState.INTERRUPTED, engine.state.value)
            withTimeout(3000) { while (engine.state.value != RecordingState.RECORDING) delay(10) }
        } finally {
            job.cancelAndJoin()
        }
        assertEquals(listOf(1, 2), counts)
        assertTrue(after.closed)
    }

    @Test fun stopDuringCallCancelsResume() = runBlocking {
        var opens = 0
        val engine = AudioCaptureEngine({ opens++; Input(1) }, Dispatchers.Unconfined) { true }
        val job = launch(start = CoroutineStart.UNDISPATCHED) { engine.capture { _, _ -> } }
        assertEquals(RecordingState.INTERRUPTED, engine.state.value)
        job.cancelAndJoin()
        assertEquals(0, opens)
        assertEquals(RecordingState.STOPPED, engine.state.value)
    }

    @Test fun failedOpenAllowsRetry() = runBlocking {
        var attempts = 0
        val engine = AudioCaptureEngine({ attempts++; throw SecurityException() }, Dispatchers.Unconfined)
        repeat(2) {
            assertTrue(runCatching { engine.capture { _, _ -> } }.exceptionOrNull() is SecurityException)
        }
        assertEquals(2, attempts)
    }
}
