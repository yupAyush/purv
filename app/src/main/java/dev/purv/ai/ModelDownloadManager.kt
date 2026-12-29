package dev.purv.ai

import android.content.Context
import android.net.Uri
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Singleton

enum class Model(val fileName: String, val hash: String) {
    Tiny("ggml-tiny.bin", "be07e048e1e599ad46341c8d2a135645097a538221678b7acdd1b1919c6e1b21"),
    Base("ggml-base.bin", "60ed5bc3dd14eea856493d334349b405782ddcaf0028d4b5df4088345fba2efe");
    val url get() = Uri.parse("https://huggingface.co/ggerganov/whisper.cpp/resolve/main/$fileName")
}

@Singleton
class ModelDownloadManager @Inject constructor(@ApplicationContext private val app: Context) {
    private val root by lazy { File(app.noBackupFilesDir, "models/whisper").apply { mkdirs() } }
    fun file(model: Model) = File(root, model.fileName)

    // Network access stays in the browser. Import only a known multilingual model.
    @Synchronized fun install(uri: Uri): Model {
        val tmp = File(root, "import.part")
        val digest = MessageDigest.getInstance("SHA-256")
        try {
            checkNotNull(app.contentResolver.openInputStream(uri)).use { source ->
                tmp.outputStream().use { sink ->
                    val buffer = ByteArray(65536)
                    var total = 0L
                    while (true) {
                        val n = source.read(buffer)
                        if (n < 0) break
                        total += n
                        require(total <= 150_000_000)
                        digest.update(buffer, 0, n)
                        sink.write(buffer, 0, n)
                    }
                    sink.fd.sync()
                }
            }
            val hash = digest.digest().joinToString("") { "%02x".format(it) }
            val model = Model.entries.first { it.hash == hash }
            check(tmp.renameTo(file(model)))
            return model
        } finally {
            tmp.delete()
        }
    }
}
