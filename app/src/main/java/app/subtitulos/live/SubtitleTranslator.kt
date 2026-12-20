package app.subtitulos.live

import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.TranslatorOptions
import kotlinx.coroutines.tasks.await

/** Traduce texto de un idioma a otro dentro del móvil con ML Kit (sin enviar nada a servidores). */
class SubtitleTranslator(sourceLanguage: String, targetLanguage: String = TranslateLanguage.SPANISH) {

    private val translator = Translation.getClient(
        TranslatorOptions.Builder()
            .setSourceLanguage(sourceLanguage)
            .setTargetLanguage(targetLanguage)
            .build()
    )

    /** Descarga el modelo la primera vez (necesita conexión); después funciona sin ella. */
    suspend fun prepare() {
        translator.downloadModelIfNeeded(DownloadConditions.Builder().build()).await()
    }

    suspend fun translate(text: String): String = translator.translate(text).await()

    fun close() = translator.close()
}

/**
 * Reúne un traductor por idioma de origen. Así, aunque Whisper detecte que una frase está en
 * otro idioma, se traduce con el modelo adecuado.
 */
class TranslatorHub(private val target: String = TranslateLanguage.SPANISH) {

    private val translators = mutableMapOf<String, SubtitleTranslator?>()

    @Synchronized
    private fun get(language: String): SubtitleTranslator? =
        translators.getOrPut(language) {
            // Si ML Kit no conoce el idioma, devolvemos null y se mostrará el texto original
            TranslateLanguage.fromLanguageTag(language)?.let { SubtitleTranslator(it, target) }
        }

    /** Descarga los modelos de los idiomas indicados. Devuelve los que fallaron. */
    suspend fun prepare(languages: List<String>): List<String> {
        val failed = mutableListOf<String>()
        for (language in languages) {
            if (language == target) continue
            try {
                get(language)?.prepare()
            } catch (e: Exception) {
                failed += language
            }
        }
        return failed
    }

    suspend fun translate(text: String, language: String): String {
        if (language == target) return text
        val translator = get(language) ?: return text
        return try {
            translator.translate(text)
        } catch (e: Exception) {
            text
        }
    }

    @Synchronized
    fun close() {
        translators.values.forEach { it?.close() }
        translators.clear()
    }
}
