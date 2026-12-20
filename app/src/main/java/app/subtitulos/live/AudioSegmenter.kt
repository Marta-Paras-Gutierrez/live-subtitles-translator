package app.subtitulos.live

import kotlin.math.sqrt

/**
 * Detector de voz muy sencillo: va acumulando audio mientras hay sonido y,
 * cuando hay un silencio corto (o se llega al máximo), entrega el trozo completo.
 * Así Whisper recibe frases enteras en lugar de audio continuo.
 */
class AudioSegmenter(
    private val sampleRate: Int = 16_000,
    private val onSegment: (ShortArray) -> Unit,
    private val onLevel: (Int) -> Unit,
) {
    private val buffer = ShortArray(sampleRate * MAX_SEGMENT_SECONDS)
    private var size = 0
    private var silentMs = 0
    private var speaking = false

    fun feed(chunk: ShortArray, length: Int) {
        if (length <= 0) return
        val ms = length * 1000 / sampleRate
        val level = rms(chunk, length)
        onLevel(level)

        if (level > SPEECH_THRESHOLD) {
            speaking = true
            silentMs = 0
        } else if (speaking) {
            silentMs += ms
        }

        if (speaking) {
            val n = minOf(length, buffer.size - size)
            System.arraycopy(chunk, 0, buffer, size, n)
            size += n
            if (silentMs >= SILENCE_END_MS || size >= buffer.size) flush()
        }
    }

    private fun flush() {
        // Ignora trozos de menos de medio segundo
        if (size > sampleRate / 2) onSegment(buffer.copyOf(size))
        size = 0
        silentMs = 0
        speaking = false
    }

    private fun rms(data: ShortArray, length: Int): Int {
        var sum = 0.0
        for (i in 0 until length) {
            val v = data[i].toDouble()
            sum += v * v
        }
        return sqrt(sum / length).toInt()
    }

    companion object {
        private const val SPEECH_THRESHOLD = 500   // escala 0..32768, se ajustará en las pruebas
        private const val SILENCE_END_MS = 600
        private const val MAX_SEGMENT_SECONDS = 8
    }
}
