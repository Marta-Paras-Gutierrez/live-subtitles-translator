package app.subtitulos.live

import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.k2fsa.sherpa.onnx.OfflineWhisperModelConfig
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Whisper ejecutándose en el propio móvil mediante sherpa-onnx.
 *
 * [candidates] son los idiomas que pueden aparecer ("th", "en", "ko"...). El primero es el principal.
 * - Con un solo idioma, Whisper lo usa siempre.
 * - Con varios, Whisper detecta el idioma de cada frase, pero solo entre esos candidatos.
 *   Cuantos menos candidatos, menos se equivoca.
 */
class WhisperTranscriber(
    files: ModelFiles,
    private val candidates: List<String>,
    numThreads: Int = 4,
) : Transcriber {

    private val recognizer: OfflineRecognizer
    private val mutex = Mutex()
    private val detectLanguage = candidates.size > 1

    init {
        require(candidates.isNotEmpty()) { "Hace falta al menos un idioma" }
        val config = OfflineRecognizerConfig(
            featConfig = FeatureConfig(sampleRate = 16_000, featureDim = 80),
            modelConfig = OfflineModelConfig(
                whisper = OfflineWhisperModelConfig(
                    encoder = files.encoder.absolutePath,
                    decoder = files.decoder.absolutePath,
                    // Vacío = detectar el idioma de cada frase
                    language = if (detectLanguage) "" else candidates.first(),
                    task = "transcribe", // la traducción a español la hace ML Kit
                ),
                tokens = files.tokens.absolutePath,
                numThreads = numThreads,
                provider = "cpu",
                modelType = "whisper",
            ),
        )
        recognizer = OfflineRecognizer(config = config)
    }

    override suspend fun transcribe(pcm: ShortArray): Transcription? =
        mutex.withLock {
            val samples = FloatArray(pcm.size) { pcm[it] / 32768f }
            val stream = recognizer.createStream()
            try {
                if (detectLanguage) {
                    stream.setOption("language_candidates", candidates.joinToString(","))
                }
                stream.acceptWaveform(samples, 16_000)
                recognizer.decode(stream)
                val result = recognizer.getResult(stream)
                val text = result.text.trim()
                if (isNoise(text)) {
                    null
                } else {
                    val detected = result.lang.removePrefix("<|").removeSuffix("|>").trim()
                    Transcription(text, detected.ifEmpty { candidates.first() })
                }
            } finally {
                stream.release()
            }
        }

    /** Espera a que acabe el reconocimiento en curso y libera el modelo. */
    suspend fun release() = mutex.withLock { recognizer.release() }

    /** Whisper a veces "inventa" frases en silencios o música; descarta las más típicas. */
    private fun isNoise(text: String): Boolean {
        if (text.length < 2) return true
        val lower = text.lowercase().trim(' ', '.', '!', '¡', '♪')
        return lower in JUNK
    }

    companion object {
        private val JUNK = setOf(
            "thank you", "thanks for watching", "you", "bye",
            "ขอบคุณที่รับชม", "ขอบคุณครับ", "ขอบคุณค่ะ",
        )
    }
}
