package app.subtitulos.live

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream
import java.io.BufferedInputStream
import java.io.File
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import kotlin.coroutines.coroutineContext

/**
 * Modelos de voz disponibles.
 * - Whisper (tiny/base/small): sirve para muchos idiomas, pero en el móvil es lento.
 * - THAI_ZIPFORMER: modelo hecho solo para tailandés. Es mucho más rápido y ligero que Whisper.
 *   Si [fixedLanguage] no es null, la app usa siempre ese idioma.
 *
 * Si [archiveUrl] no es null, el modelo se descarga como un único archivo .tar.bz2
 * (release de sherpa-onnx en GitHub) y se extraen solo los ficheros necesarios.
 * Si es null, los ficheros se bajan uno a uno de Hugging Face (repositorio [repo]).
 */
enum class WhisperSize(
    val id: String,
    val label: String,
    val repo: String,
    val fixedLanguage: String? = null,
    val archiveUrl: String? = null,
) {
    THAI_ZIPFORMER(
        "zipformer-thai", "Solo tailandés, rápido (recomendado para tailandés)",
        "sherpa-onnx-zipformer-thai-2024-06-20", fixedLanguage = "th",
        archiveUrl = "https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/" +
            "sherpa-onnx-zipformer-thai-2024-06-20.tar.bz2",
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
 * Descarga y guarda los modelos de voz en el almacenamiento privado de la app.
 * Se descargan una sola vez, por HTTPS. Después funcionan sin conexión.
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

        val archive = size.archiveUrl
        if (archive != null) {
            downloadArchive(URL(archive), target, onProgress)
            return@withContext
        }

        val list = listOfNotNull(target.tokens, target.encoder, target.decoder, target.joiner)
        list.forEachIndexed { index, file ->
            if (file.isFile && file.length() > 0) return@forEachIndexed
            val url = URL("$BASE_URL/${size.repo}/resolve/main/${file.name}")
            downloadFile(url, file) { percent ->
                onProgress("Descargando ${index + 1}/${list.size}: $percent%")
            }
        }
    }

    /**
     * Descarga un .tar.bz2 y lo descomprime al vuelo, guardando solo los ficheros del modelo
     * (sin test_wavs ni versiones que no usamos).
     */
    private suspend fun downloadArchive(url: URL, target: ModelFiles, onProgress: (String) -> Unit) {
        val wanted = listOfNotNull(target.encoder, target.decoder, target.tokens, target.joiner)
            .associateBy { it.name }
        val connection = openConnection(url)
        try {
            if (connection.responseCode != HttpURLConnection.HTTP_OK) {
                throw IOException("Error ${connection.responseCode} al descargar el modelo")
            }
            val total = connection.contentLengthLong
            val counting = CountingInputStream(connection.inputStream)
            var lastPercent = -1

            fun report() {
                if (total > 0) {
                    val percent = (counting.count * 100 / total).toInt().coerceAtMost(100)
                    if (percent != lastPercent) {
                        lastPercent = percent
                        onProgress("Descargando el modelo: $percent%")
                    }
                }
            }

            TarArchiveInputStream(BZip2CompressorInputStream(BufferedInputStream(counting))).use { tar ->
                while (true) {
                    coroutineContext.ensureActive()
                    val entry = tar.nextEntry ?: break
                    if (entry.isDirectory) continue
                    // Solo usamos el nombre del fichero: así nada se puede escribir fuera de nuestra carpeta
                    val destination = wanted[File(entry.name).name] ?: continue
                    val part = File(destination.parentFile, destination.name + ".part")
                    try {
                        part.outputStream().use { output ->
                            val buffer = ByteArray(64 * 1024)
                            while (true) {
                                coroutineContext.ensureActive()
                                val read = tar.read(buffer)
                                if (read < 0) break
                                output.write(buffer, 0, read)
                                report()
                            }
                        }
                        if (!part.renameTo(destination)) {
                            throw IOException("No se pudo guardar ${destination.name}")
                        }
                    } finally {
                        if (part.exists()) part.delete()
                    }
                }
            }
        } finally {
            connection.disconnect()
        }

        if (!target.allExist()) {
            throw IOException("El archivo descargado no contiene todos los ficheros del modelo")
        }
    }

    private suspend fun downloadFile(url: URL, destination: File, onPercent: (Int) -> Unit) {
        val part = File(destination.parentFile, destination.name + ".part")
        val connection = openConnection(url)
        try {
            if (connection.responseCode != HttpURLConnection.HTTP_OK) {
                throw IOException("Error ${connection.responseCode} al descargar ${destination.name}")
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
                throw IOException("Descarga incompleta de ${destination.name}")
            }
            if (!part.renameTo(destination)) {
                throw IOException("No se pudo guardar ${destination.name}")
            }
        } finally {
            connection.disconnect()
            if (part.exists()) part.delete()
        }
    }

    private fun openConnection(url: URL): HttpURLConnection =
        (url.openConnection() as HttpURLConnection).apply {
            connectTimeout = 20_000
            readTimeout = 30_000
            instanceFollowRedirects = true
        }

    fun delete(size: WhisperSize) {
        File(root, "whisper-${size.id}").deleteRecursively()
    }

    /** Cuenta los bytes que se han leído, para mostrar el progreso de la descarga. */
    private class CountingInputStream(input: InputStream) : FilterInputStream(input) {
        var count = 0L
            private set

        override fun read(): Int = super.read().also { if (it >= 0) count++ }

        override fun read(b: ByteArray, off: Int, len: Int): Int =
            super.read(b, off, len).also { if (it > 0) count += it }
    }

    companion object {
        private const val BASE_URL = "https://huggingface.co/csukuangfj"
    }
}
