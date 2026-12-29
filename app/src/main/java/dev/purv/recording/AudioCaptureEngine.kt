package dev.purv.recording

import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex

fun interface PcmSink {
    // Borrowed until return. Consume only the first count samples.
    fun accept(buffer: ShortArray, count: Int)
}

interface AudioInput : AutoCloseable {
    fun start()
    fun read(buffer: ShortArray): Int
}

class MicrophoneBusy : IllegalStateException()

class AudioCaptureEngine(
    private val open: () -> AudioInput,
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val callActive: () -> Boolean = { false }
) {
    private val gate = Mutex()
    private val states = RecordingStateManager()
    val state = states.state

    suspend fun capture(sink: PcmSink) {
        check(gate.tryLock()) { "Capture already active" }
        try {
            states.move(RecordingState.STARTING)
            withContext(dispatcher) {
                var retries = 0
                while (isActive) {
                    try {
                        if (callActive()) throw MicrophoneBusy()
                        open().use { input ->
                            ensureActive()
                            input.start()
                            val frame = ShortArray(320)
                            try {
                                var emptyReads = 0
                                while (isActive) {
                                    val count = input.read(frame)
                                    check(count in 0..frame.size) { "Audio input error $count" }
                                    if (count == 0) {
                                        check(++emptyReads < 400) { "Microphone stalled" }
                                        delay(5)
                                        continue
                                    }
                                    emptyReads = 0
                                    retries = 0
                                    ensureActive()
                                    if (state.value != RecordingState.RECORDING)
                                        states.move(RecordingState.RECORDING)
                                    sink.accept(frame, count)
                                }
                            } finally {
                                frame.fill(0)
                            }
                        }
                    } catch (failure: MicrophoneBusy) {
                        ensureActive()
                        // Allow the audio route to settle after a call. Never retry sink errors.
                        if (state.value != RecordingState.INTERRUPTED)
                            states.move(RecordingState.INTERRUPTED)
                        if (callActive()) retries = 0
                        else if (++retries > 10) throw failure
                        delay(1000)
                    }
                }
            }
        } finally {
            states.move(RecordingState.STOPPING)
            states.move(RecordingState.STOPPED)
            gate.unlock()
        }
    }
}
