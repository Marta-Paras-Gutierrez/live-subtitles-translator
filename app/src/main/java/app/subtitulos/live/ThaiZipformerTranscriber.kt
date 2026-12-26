package app.subtitulos.live

import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.k2fsa.sherpa.onnx.OfflineTransducerModelConfig
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Reconocimiento de voz solo para tailandés (modelo Zipformer entrenado con GigaSpeech2).
 * A diferencia de Whisper, no procesa siempre 30 segundos de audio, así que es mucho más rápido.
 * No detecta idiomas: todo lo que oye lo interpreta como tailandés.
 */
class ThaiZipformerTranscriber(
    files: ModelFiles,
    numThreads: Int = 4,
) : Transcriber {

    private val recognizer: OfflineRecognizer
    private val mutex = Mutex()

    init {
        val joiner = requireNotNull(files.joiner) { "Falta el archivo joiner del modelo" }
        val config = OfflineRecognizerConfig(
            featConfig = FeatureConfig(sampleRate = 16_000, featureDim = 80),
            modelConfig = OfflineModelConfig(
                transducer = OfflineTransducerModelConfig(
                    encoder = files.encoder.absolutePath,
                    decoder = files.decoder.absolutePath,
                    joiner = joiner.absolutePath,
                ),
                tokens = files.tokens.absolutePath,
                numThreads = numThreads,
                provider = "cpu",
                modelType = "transducer",
            ),
        )
        recognizer = OfflineRecognizer(config = config)
    }

    override suspend fun transcribe(pcm: ShortArray): Transcription? =
        mutex.withLock {
            val samples = FloatArray(pcm.size) { pcm[it] / 32768f }
            val stream = recognizer.createStream()
            try {
                stream.acceptWaveform(samples, 16_000)
                recognizer.decode(stream)
                val text = recognizer.getResult(stream).text.trim()
                if (text.length < 2) null else Transcription(text, "th")
            } finally {
                stream.release()
            }
        }

    override suspend fun release() = mutex.withLock { recognizer.release() }
}
