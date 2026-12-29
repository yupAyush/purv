package dev.purv.ai

import java.io.File
import kotlinx.coroutines.*

interface TranscriptionEngine : AutoCloseable {
    suspend fun run(samples: ShortArray, count: Int, report: (Int) -> Unit): String
}

class WhisperCppEngine(model: File) : TranscriptionEngine {
    private external fun load(path: String): Long
    private external fun infer(handle: Long, samples: ShortArray, count: Int): ByteArray?
    private external fun abort(handle: Long)
    private external fun progress(handle: Long): Int
    private external fun unload(handle: Long)
    private var handle: Long
    init {
        check(model.isFile) { "Import a model first" }
        System.loadLibrary("purv_ai")
        handle = load(model.absolutePath)
        check(handle != 0L)
    }

    override suspend fun run(samples: ShortArray, count: Int, report: (Int) -> Unit) =
        coroutineScope {
            ensureActive()
            // Join the observer before use {} frees the native session.
            val observer = launch(Dispatchers.Default, start = CoroutineStart.UNDISPATCHED) {
                try {
                    while (isActive) {
                        delay(500)
                        report(progress(handle))
                    }
                } finally {
                    if (!this@coroutineScope.isActive) abort(handle)
                }
            }
            try {
                val bytes = infer(handle, samples, count)
                ensureActive()
                checkNotNull(bytes).decodeToString().trim()
            } finally {
                observer.cancel()
            }
        }

    override fun close() {
        if (handle != 0L) unload(handle)
        handle = 0L
    }
}
