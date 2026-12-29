package dev.purv.recording

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class RecordingState {
    IDLE, STARTING, RECORDING, INTERRUPTED, STOPPING, STOPPED;

    fun permits(next: RecordingState) = when (this) {
        IDLE, STOPPED -> next == STARTING
        STARTING -> next == RECORDING || next == INTERRUPTED || next == STOPPING
        RECORDING -> next == INTERRUPTED || next == STOPPING
        INTERRUPTED -> next == RECORDING || next == STOPPING
        STOPPING -> next == STOPPED
    }
}

class RecordingStateManager {
    private val current = MutableStateFlow(RecordingState.IDLE)
    val state = current.asStateFlow()

    @Synchronized
    fun move(next: RecordingState) {
        check(current.value.permits(next))
        current.value = next
    }
}
