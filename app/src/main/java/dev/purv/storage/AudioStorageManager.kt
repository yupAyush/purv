package dev.purv.storage

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.purv.data.*
import dev.purv.recording.OpusEncoder
import java.io.*
import java.security.KeyStore
import javax.crypto.*
import javax.crypto.spec.GCMParameterSpec
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class AudioStorageManager @Inject constructor(@ApplicationContext private val context: Context) {
    private val root by lazy { File(context.noBackupFilesDir, "chunks").apply { mkdirs() } }
    private val keys by lazy { KeyStore.getInstance("AndroidKeyStore").apply { load(null) } }
    private fun alias(c: AudioChunkEntity) = "purv.${c.id}"
    private fun file(c: AudioChunkEntity): File {
        require(c.filePath == "${c.id}.gcm" && '/' !in c.id)
        return File(root, c.filePath)
    }
    private fun part(c: AudioChunkEntity) = File(root, file(c).name + ".part")
    private fun aad(c: AudioChunkEntity) =
        "v1|${c.id}|${c.sessionId}|${c.firstSample}|${c.sampleCount}".toByteArray()

    internal fun enoughSpace(allocatable: Long, available: Long): Boolean {
        val frames = CHUNK / 320 + 1L
        val required = 12 + 16 + 2 + frames * (1275 + 2)
        return minOf(allocatable, available) >= required
    }

    private var refreshAt = 0L
    private var budget = 0L
    fun checkSpace() {
        // Follow Android's device-specific low-space threshold.
        val now = android.os.SystemClock.elapsedRealtime()
        if (now >= refreshAt) {
            val manager = checkNotNull(context.getSystemService(android.os.storage.StorageManager::class.java))
            budget = manager.getAllocatableBytes(manager.getUuidForPath(root))
            refreshAt = now + 30_000
        }
        if (!enoughSpace(budget, root.usableSpace))
            throw IOException("Insufficient storage")
    }

    fun write(c: AudioChunkEntity, pcm: ShortArray): Long {
        val packet = OpusEncoder.encode(pcm, c.sampleCount)
        val generator = KeyGenerator.getInstance("AES", "AndroidKeyStore")
        generator.init(KeyGenParameterSpec.Builder(alias(c),
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setKeySize(256).setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, generator.generateKey())
        check(cipher.iv.size == 12)
        cipher.updateAAD(aad(c))
        FileOutputStream(part(c)).use {
            it.write(cipher.iv)
            it.write(cipher.doFinal(packet))
            it.fd.sync()
        }
        packet.fill(0)
        check(part(c).renameTo(file(c)))
        val length = file(c).length()
        budget -= length
        return length
    }

    fun finalizedSize(c: AudioChunkEntity): Long = file(c).length()

    fun read(c: AudioChunkEntity): ShortArray {
        val f = file(c)
        if (f.length() !in 29L..2_000_028L) throw javax.crypto.AEADBadTagException()
        val data = f.readBytes()
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, keys.getKey(alias(c), null), GCMParameterSpec(128, data, 0, 12))
        cipher.updateAAD(aad(c))
        val packet = cipher.doFinal(data, 12, data.size - 12)
        return try { OpusEncoder.decode(packet, c.sampleCount) } finally { packet.fill(0) }
    }

    internal fun destroy(c: AudioChunkEntity) {
        require(c.status == Status.DELETING)
        if (keys.containsAlias(alias(c))) keys.deleteEntry(alias(c))
        for (f in listOf(part(c), file(c))) check(!f.exists() || f.delete())
    }
}
