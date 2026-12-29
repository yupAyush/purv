package dev.purv.playback

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.*
import dev.purv.data.Slice
import dev.purv.repository.SavedAudioRepository
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder

// Expose a seekable virtual WAV. Only one authenticated Opus chunk is decoded at once.
@UnstableApi
class RecordingSource(private val library: SavedAudioRepository, private val id: String) :
    BaseDataSource(false) {
    private var sourceUri: Uri? = null
    private var parts = emptyList<Slice>()
    private var offsets = LongArray(0)
    private var header = ByteArray(0)
    private var position = 0L
    private var remaining = 0L
    private var index = -1
    private var pcm = ShortArray(0)

    override fun getUri() = sourceUri

    override fun open(dataSpec: DataSpec): Long = io {
        transferInitializing(dataSpec)
        parts = library.slices(id)
        var length = 44L
        offsets = LongArray(parts.size) { i ->
            val start = length
            length += (parts[i].untilSample - parts[i].fromSample) * 2L
            start
        }
        header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
            .put("RIFF".toByteArray()).putInt((length - 8).toInt())
            .put("WAVEfmt ".toByteArray()).putInt(16).putShort(1).putShort(1)
            .putInt(16000).putInt(32000).putShort(2).putShort(16)
            .put("data".toByteArray()).putInt((length - 44).toInt()).array()
        position = dataSpec.position
        require(position in 0..length)
        remaining = length - position
        if (dataSpec.length != C.LENGTH_UNSET.toLong()) remaining = minOf(remaining, dataSpec.length)
        sourceUri = dataSpec.uri
        transferStarted(dataSpec)
        remaining
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int = io {
        if (length == 0) return@io 0
        if (remaining == 0L) return@io C.RESULT_END_OF_INPUT
        var n = minOf(length.toLong(), remaining).toInt()
        if (position < 44) {
            n = minOf(n, 44 - position.toInt())
            header.copyInto(buffer, offset, position.toInt(), position.toInt() + n)
        } else {
            val match = offsets.binarySearch(position)
            val i = if (match >= 0) match else -match - 2
            val part = parts[i]
            if (i != index) {
                pcm.fill(0)
                pcm = library.decode(part)
                index = i
            }
            val cursor = part.fromSample * 2 + (position - offsets[i]).toInt()
            n = minOf(n, part.untilSample * 2 - cursor)
            for (k in 0 until n) {
                val byte = cursor + k
                buffer[offset + k] = (pcm[byte / 2].toInt() shr ((byte and 1) * 8)).toByte()
            }
        }
        position += n
        remaining -= n
        bytesTransferred(n)
        n
    }

    override fun close() {
        pcm.fill(0)
        pcm = ShortArray(0)
        index = -1
        if (sourceUri != null) transferEnded()
        sourceUri = null
    }

    private inline fun <T> io(block: () -> T): T = try { block() }
    catch (e: Exception) { throw IOException("Recording unavailable", e) }
}
