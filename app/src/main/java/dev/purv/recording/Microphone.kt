package dev.purv.recording

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.SystemClock

const val SAMPLE_RATE = 16_000

class Microphone private constructor(
    private val context: Context,
    private val recorder: AudioRecord
) : AudioInput {
    companion object {
        fun callActive(context: Context): Boolean =
            when (context.getSystemService(AudioManager::class.java)?.mode) {
                AudioManager.MODE_RINGTONE, AudioManager.MODE_IN_CALL,
                AudioManager.MODE_IN_COMMUNICATION, AudioManager.MODE_CALL_SCREENING,
                AudioManager.MODE_CALL_REDIRECT, AudioManager.MODE_COMMUNICATION_REDIRECT -> true
                else -> false
            }

        fun open(context: Context): Microphone {
            val mask = AudioFormat.CHANNEL_IN_MONO
            val encoding = AudioFormat.ENCODING_PCM_16BIT
            val minimum = AudioRecord.getMinBufferSize(SAMPLE_RATE, mask, encoding)
            check(minimum > 0) { "Unsupported microphone format" }
            if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) !=
                PackageManager.PERMISSION_GRANTED) throw SecurityException()
            return Microphone(context, AudioRecord(
                MediaRecorder.AudioSource.MIC, SAMPLE_RATE, mask, encoding,
                maxOf(minimum * 2, SAMPLE_RATE / 5)
            ))
        }
    }

    private var route: Int? = null
    private var nextCheck = 0L

    override fun start() {
        try {
            recorder.startRecording()
        } catch (_: IllegalStateException) {
            throw MicrophoneBusy()
        }
        if (recorder.recordingState != AudioRecord.RECORDSTATE_RECORDING) throw MicrophoneBusy()
    }

    override fun read(buffer: ShortArray): Int {
        val now = SystemClock.elapsedRealtime()
        if (now >= nextCheck) {
            nextCheck = now + 250
            if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) !=
                PackageManager.PERMISSION_GRANTED) throw SecurityException()
            if (callActive(context) || recorder.recordingState != AudioRecord.RECORDSTATE_RECORDING ||
                recorder.activeRecordingConfiguration?.isClientSilenced == true) throw MicrophoneBusy()
            val device = recorder.routedDevice?.id
            if (route != null && route != device) throw MicrophoneBusy()
            route = device
        }
        return recorder.read(buffer, 0, buffer.size, AudioRecord.READ_NON_BLOCKING).also {
            if (it == AudioRecord.ERROR_DEAD_OBJECT || it < 0 && callActive(context)) throw MicrophoneBusy()
        }
    }

    override fun close() {
        try {
            if (recorder.recordingState == AudioRecord.RECORDSTATE_RECORDING) recorder.stop()
        } finally {
            recorder.release()
        }
    }
}
