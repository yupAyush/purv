package dev.purv.recording

object OpusEncoder {
    init { System.loadLibrary("purv") }
    private external fun pack(pcm: ShortArray, n: Int): ByteArray?
    private external fun unpack(data: ByteArray, n: Int): ShortArray?
    fun encode(pcm: ShortArray, count: Int) = checkNotNull(pack(pcm, count))
    fun decode(bytes: ByteArray, count: Int) = checkNotNull(unpack(bytes, count))
}
