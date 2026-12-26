package app.subtitulos.live

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioPlaybackCaptureConfiguration
import android.media.AudioRecord
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import androidx.core.app.ServiceCompat
import androidx.core.content.IntentCompat
import com.google.mlkit.nl.translate.TranslateLanguage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicInteger

/**
 * Servicio en primer plano que:
 * 1) captura el audio que suena en el móvil (TikTok, YouTube, etc.),
 * 2) lo trocea por frases,
 * 3) lo transcribe con Whisper y lo traduce con ML Kit,
 * 4) lo muestra como subtítulo flotante.
 */
class CaptureService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val mainHandler = Handler(Looper.getMainLooper())

    private var projection: MediaProjection? = null
    private var record: AudioRecord? = null
    private var captureThread: Thread? = null
    @Volatile private var running = false

    private lateinit var overlay: SubtitleOverlay
    @Volatile private var transcriber: Transcriber? = null
    private var translator: TranslatorHub? = null
    private var sourceLanguage: String = TranslateLanguage.ENGLISH
    private var candidates: List<String> = listOf(TranslateLanguage.ENGLISH)
    private var selectedSize: WhisperSize = WhisperSize.SMALL
    private val pending = AtomicInteger(0)

    private val clearSubtitle = Runnable { if (::overlay.isInitialized) overlay.setText("") }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (running) return START_NOT_STICKY

        val resultCode = intent?.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED)
            ?: Activity.RESULT_CANCELED
        val data = intent?.let { IntentCompat.getParcelableExtra(it, EXTRA_DATA, Intent::class.java) }
        if (resultCode != Activity.RESULT_OK || data == null) {
            stopSelf()
            return START_NOT_STICKY
        }
        sourceLanguage = intent.getStringExtra(EXTRA_SOURCE_LANGUAGE) ?: TranslateLanguage.ENGLISH
        val others = intent.getStringArrayExtra(EXTRA_OTHER_LANGUAGES)?.toList().orEmpty()
        candidates = (listOf(sourceLanguage) + others).distinct()
        val size = WhisperSize.values().firstOrNull { it.id == intent.getStringExtra(EXTRA_MODEL_SIZE) }
            ?: WhisperSize.SMALL
        // Los modelos de un solo idioma (tailandés) ignoran el resto de idiomas marcados
        size.fixedLanguage?.let { fixed ->
            sourceLanguage = fixed
            candidates = listOf(fixed)
        }
        selectedSize = size

        startAsForeground()

        val manager = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        projection = manager.getMediaProjection(resultCode, data)?.also { mp ->
            // Obligatorio desde Android 14: registrar callback antes de capturar
            mp.registerCallback(object : MediaProjection.Callback() {
                override fun onStop() {
                    stopSelf()
                }
            }, mainHandler)
        }
        if (projection == null) {
            stopSelf()
            return START_NOT_STICKY
        }

        overlay = SubtitleOverlay(this).also { it.show() }
        postText("Cargando el modelo de voz…")
        loadModels(size)
        startCapture()
        return START_NOT_STICKY
    }

    private fun startAsForeground() {
        val channelId = "captura_audio"
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(channelId, "Subtítulos en vivo", NotificationManager.IMPORTANCE_LOW)
        )
        val stopIntent = Intent(this, CaptureService::class.java).setAction(ACTION_STOP)
        val stopPending = PendingIntent.getService(this, 0, stopIntent, PendingIntent.FLAG_IMMUTABLE)
        val notification: Notification = Notification.Builder(this, channelId)
            .setContentTitle("Subtítulos en vivo activos")
            .setContentText("Toca \"Detener\" para parar la captura de audio")
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .addAction(
                Notification.Action.Builder(
                    Icon.createWithResource(this, android.R.drawable.ic_menu_close_clear_cancel),
                    "Detener",
                    stopPending
                ).build()
            )
            .setOngoing(true)
            .build()

        ServiceCompat.startForeground(
            this, NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
        )
    }

    /** Carga Whisper y el traductor en segundo plano (puede tardar unos segundos). */
    private fun loadModels(size: WhisperSize) {
        val hub = TranslatorHub()
        translator = hub
        scope.launch {
            // La primera vez descarga el modelo de traducción de cada idioma (necesita conexión)
            val failed = hub.prepare(candidates)
            if (failed.isNotEmpty()) {
                postText("No se pudo preparar la traducción de: ${failed.joinToString()} (¿hay conexión? Solo hace falta la primera vez)")
                return@launch
            }
            try {
                val files = ModelManager(this@CaptureService).files(size)
                if (!files.allExist()) {
                    postText("Falta el modelo de voz. Descárgalo desde la pantalla principal.")
                    return@launch
                }
                transcriber = if (selectedSize == WhisperSize.THAI_ZIPFORMER) {
                    ThaiZipformerTranscriber(files)
                } else {
                    WhisperTranscriber(files, candidates)
                }
                postText("Listo. Reproduce un vídeo.", autoClear = true)
            } catch (e: Throwable) {
                postText("No se pudo cargar el modelo de voz: ${e.message}")
            }
        }
    }

    private fun startCapture() {
        val mp = projection ?: return

        val config = AudioPlaybackCaptureConfiguration.Builder(mp)
            .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
            .addMatchingUsage(AudioAttributes.USAGE_GAME)
            .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN)
            .build()

        val format = AudioFormat.Builder()
            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .setSampleRate(SAMPLE_RATE)
            .setChannelMask(AudioFormat.CHANNEL_IN_MONO)
            .build()

        val minBuffer = AudioRecord.getMinBufferSize(
            SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT
        )

        val rec = try {
            AudioRecord.Builder()
                .setAudioFormat(format)
                .setBufferSizeInBytes(maxOf(minBuffer, SAMPLE_RATE))
                .setAudioPlaybackCaptureConfig(config)
                .build()
        } catch (e: SecurityException) {
            postText("Falta el permiso de audio")
            stopSelf()
            return
        }
        record = rec

        val segmenter = AudioSegmenter(
            sampleRate = SAMPLE_RATE,
            onSegment = { pcm -> handleSegment(pcm) },
            onLevel = { },
        )

        running = true
        rec.startRecording()
        captureThread = Thread {
            val chunk = ShortArray(SAMPLE_RATE / 10) // 100 ms
            while (running) {
                val read = rec.read(chunk, 0, chunk.size)
                if (read > 0) segmenter.feed(chunk, read) else if (read < 0) break
            }
        }.apply {
            name = "captura-audio"
            start()
        }
    }

    private fun handleSegment(pcm: ShortArray) {
        val whisper = transcriber ?: return // el modelo aún se está cargando
        // Si Whisper va por detrás, descartamos frases para que los subtítulos no se retrasen
        if (pending.get() >= MAX_PENDING) return
        pending.incrementAndGet()
        scope.launch {
            try {
                val heard = whisper.transcribe(pcm) ?: return@launch
                val translated = translator?.translate(heard.text, heard.language) ?: heard.text
                // Debajo de la traducción se ve el idioma detectado y el texto original (modo de prueba)
                postText(translated, autoClear = true, original = "[${heard.language}] ${heard.text}")
            } finally {
                pending.decrementAndGet()
            }
        }
    }

    /** Muestra un texto; con autoClear desaparece solo tras unos segundos sin voz. */
    private fun postText(text: String, autoClear: Boolean = false, original: String? = null) {
        mainHandler.post {
            if (!::overlay.isInitialized) return@post
            mainHandler.removeCallbacks(clearSubtitle)
            overlay.setText(text, original)
            if (autoClear) mainHandler.postDelayed(clearSubtitle, CLEAR_AFTER_MS)
        }
    }

    override fun onDestroy() {
        running = false
        captureThread?.join(500)
        record?.run {
            try { stop() } catch (_: IllegalStateException) { }
            release()
        }
        record = null
        projection?.stop()
        projection = null
        translator?.close()
        mainHandler.removeCallbacks(clearSubtitle)
        if (::overlay.isInitialized) overlay.hide()
        scope.cancel()
        val whisper = transcriber
        transcriber = null
        if (whisper != null) {
            // Espera a que termine cualquier reconocimiento en curso antes de liberar el modelo
            CoroutineScope(Dispatchers.Default).launch { whisper.release() }
        }
        super.onDestroy()
    }

    companion object {
        const val ACTION_STOP = "app.subtitulos.live.STOP"
        const val EXTRA_RESULT_CODE = "result_code"
        const val EXTRA_DATA = "projection_data"
        const val EXTRA_SOURCE_LANGUAGE = "source_language"
        const val EXTRA_OTHER_LANGUAGES = "other_languages"
        const val EXTRA_MODEL_SIZE = "model_size"
        private const val NOTIFICATION_ID = 1
        private const val SAMPLE_RATE = 16_000
        private const val MAX_PENDING = 3
        private const val CLEAR_AFTER_MS = 6_000L
    }
}
