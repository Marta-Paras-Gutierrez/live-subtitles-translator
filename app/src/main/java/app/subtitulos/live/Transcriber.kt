package app.subtitulos.live

/** Texto reconocido y código del idioma en el que se hablaba ("th", "en", "ko"...). */
data class Transcription(val text: String, val language: String)

/**
 * Convierte un trozo de audio (PCM 16 kHz, mono, 16 bits) en texto.
 * La implementación real es WhisperTranscriber (Whisper en el propio móvil).
 */
interface Transcriber {
    /** Devuelve el texto reconocido o null si no hay nada. */
    suspend fun transcribe(pcm: ShortArray): Transcription?

    /** Espera a que acabe el reconocimiento en curso y libera el modelo. */
    suspend fun release()
}
