package app.subtitulos.live

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import kotlin.coroutines.coroutineContext

/** Tamaños de Whisper disponibles. Más grande = más preciso, pero más lento y más pesado. */
enum class WhisperSize(val id: String, val label: String) {
    TINY("tiny", "Rápido (tiny)"),
    BASE("base", "Equilibrado (base)"),
    SMALL("small", "Preciso (small, recomendado para tailandés)"),
}

class ModelFiles(val encoder: File, val decoder: File, val tokens: File) {
    fun allExist() = listOf(encoder, decoder, tokens).all { it.isFile && it.length() > 0 }
}

/**
 * Descarga y guarda los modelos de Whisper en el almacenamiento privado de la app.
 * Se descargan una sola vez, por HTTPS, desde el repositorio de modelos de sherpa-onnx
 * en Hugging Face. Después Whisper funciona sin conexión.
 */
class ModelManager(context: Context) {

    private val root = File(context.filesDir, "models")

    fun files(size: WhisperSize): ModelFiles {
        val dir = File(root, "whisper-${size.id}")
        return ModelFiles(
            encoder = File(dir, "${size.id}-encoder.int8.onnx"),
            decoder = File(dir, "${size.id}-decoder.int8.onnx"),
            tokens = File(dir, "${size.id}-tokens.txt"),
        )
    }

    fun isInstalled(size: WhisperSize) = files(size).allExist()

    /** onProgress recibe un texto tipo "Descargando 2/3: 45%". Se puede cancelar con la corrutina. */
    suspend fun download(size: WhisperSize, onProgress: (String) -> Unit) = withContext(Dispatchers.IO) {
        val target = files(size)
        target.encoder.parentFile?.mkdirs()
        val list = listOf(target.tokens, target.encoder, target.decoder)

        list.forEachIndexed { index, file ->
            if (file.isFile && file.length() > 0) return@forEachIndexed
            val url = URL("$BASE_URL/sherpa-onnx-whisper-${size.id}/resolve/main/${file.name}")
            downloadFile(url, file) { percent ->
                onProgress("Descargando ${index + 1}/${list.size}: $percent%")
            }
        }
    }

    private suspend fun downloadFile(url: URL, destination: File, onPercent: (Int) -> Unit) {
        val part = File(destination.parentFile, destination.name + ".part")
        val connection = (url.openConnection() as HttpURLConnection).apply {
            connectTimeout = 20_000
            readTimeout = 30_000
            instanceFollowRedirects = true
        }
        try {
            if (connection.responseCode != HttpURLConnection.HTTP_OK) {
                throw java.io.IOException("Error ${connection.responseCode} al descargar ${destination.name}")
            }
            val total = connection.contentLengthLong
            var done = 0L
            var lastPercent = -1
            connection.inputStream.use { input ->
                part.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        coroutineContext.ensureActive()
                        val read = input.read(buffer)
                        if (read < 0) break
                        output.write(buffer, 0, read)
                        done += read
                        if (total > 0) {
                            val percent = (done * 100 / total).toInt()
                            if (percent != lastPercent) {
                                lastPercent = percent
                                onPercent(percent)
                            }
                        }
                    }
                }
            }
            if (total > 0 && done != total) {
                throw java.io.IOException("Descarga incompleta de ${destination.name}")
            }
            if (!part.renameTo(destination)) {
                throw java.io.IOException("No se pudo guardar ${destination.name}")
            }
        } finally {
            connection.disconnect()
            if (part.exists()) part.delete()
        }
    }

    fun delete(size: WhisperSize) {
        File(root, "whisper-${size.id}").deleteRecursively()
    }

    companion object {
        private const val BASE_URL = "https://huggingface.co/csukuangfj"
    }
}
