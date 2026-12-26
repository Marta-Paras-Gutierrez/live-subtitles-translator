package app.subtitulos.live

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import kotlin.coroutines.coroutineContext

/**
 * Modelos de voz disponibles.
 * - Whisper (tiny/base/small): sirve para muchos idiomas, pero en el móvil es lento.
 * - THAI_ZIPFORMER: modelo hecho solo para tailandés. Es mucho más rápido y ligero que Whisper.
 *   Si [fixedLanguage] no es null, la app usa siempre ese idioma.
 */
enum class WhisperSize(
    val id: String,
    val label: String,
    val repo: String,
    val fixedLanguage: String? = null,
) {
    THAI_ZIPFORMER(
        "zipformer-thai", "Solo tailandés, rápido (recomendado para tailandés)",
        "sherpa-onnx-zipformer-thai-2024-06-20", fixedLanguage = "th",
    ),
    TINY("tiny", "Whisper rápido (tiny)", "sherpa-onnx-whisper-tiny"),
    BASE("base", "Whisper equilibrado (base)", "sherpa-onnx-whisper-base"),
    SMALL("small", "Whisper preciso (small, lento)", "sherpa-onnx-whisper-small"),
}

class ModelFiles(
    val encoder: File,
    val decoder: File,
    val tokens: File,
    val joiner: File? = null, // solo los modelos transducer (Zipformer) lo usan
) {
    fun allExist() = listOfNotNull(encoder, decoder, tokens, joiner).all { it.isFile && it.length() > 0 }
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
        if (size == WhisperSize.THAI_ZIPFORMER) {
            // Nombres de archivo del modelo sherpa-onnx-zipformer-thai-2024-06-20 (versiones int8)
            return ModelFiles(
                encoder = File(dir, "encoder-epoch-12-avg-5.int8.onnx"),
                decoder = File(dir, "decoder-epoch-12-avg-5.onnx"),
                joiner = File(dir, "joiner-epoch-12-avg-5.int8.onnx"),
                tokens = File(dir, "tokens.txt"),
            )
        }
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
        val list = listOfNotNull(target.tokens, target.encoder, target.decoder, target.joiner)

        list.forEachIndexed { index, file ->
            if (file.isFile && file.length() > 0) return@forEachIndexed
            val url = URL("$BASE_URL/${size.repo}/resolve/main/${file.name}")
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
