package app.subtitulos.live

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.google.mlkit.nl.translate.TranslateLanguage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    private val languages = listOf(
        "Inglés" to TranslateLanguage.ENGLISH,
        "Tailandés" to TranslateLanguage.THAI,
        "Chino" to TranslateLanguage.CHINESE,
        "Coreano" to TranslateLanguage.KOREAN,
        "Japonés" to TranslateLanguage.JAPANESE,
    )
    private val sizes = WhisperSize.values().toList()

    private val otherBoxes = linkedMapOf<String, CheckBox>()
    private lateinit var languageSpinner: Spinner
    private lateinit var sizeSpinner: Spinner
    private lateinit var status: TextView
    private lateinit var startButton: Button
    private lateinit var modelManager: ModelManager

    private val permissionsLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
            if (hasAudioPermission()) start() else toast("Necesito el permiso de audio para capturar el sonido")
        }

    private val projectionLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            val data = result.data
            if (result.resultCode == RESULT_OK && data != null) {
                val intent = Intent(this, CaptureService::class.java).apply {
                    putExtra(CaptureService.EXTRA_RESULT_CODE, result.resultCode)
                    putExtra(CaptureService.EXTRA_DATA, data)
                    val main = languages[languageSpinner.selectedItemPosition].second
                    putExtra(CaptureService.EXTRA_SOURCE_LANGUAGE, main)
                    putExtra(
                        CaptureService.EXTRA_OTHER_LANGUAGES,
                        otherBoxes.filter { (code, box) -> box.isChecked && code != main }.keys.toTypedArray()
                    )
                    putExtra(CaptureService.EXTRA_MODEL_SIZE, sizes[sizeSpinner.selectedItemPosition].id)
                }
                ContextCompat.startForegroundService(this, intent)
                toast("Listo. Abre TikTok, Instagram o YouTube y reproduce un vídeo.")
            } else {
                toast("No se concedió la captura de audio")
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        modelManager = ModelManager(this)

        val padding = (24 * resources.displayMetrics.density).toInt()
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(padding, padding * 2, padding, padding)
        }

        layout.addView(TextView(this).apply {
            text = "Subtítulos en vivo"
            textSize = 26f
        })
        layout.addView(TextView(this).apply {
            text = "\nIdioma que se habla en el vídeo (se traduce a español):"
        })
        languageSpinner = Spinner(this).apply {
            adapter = ArrayAdapter(
                this@MainActivity,
                android.R.layout.simple_spinner_dropdown_item,
                languages.map { it.first }
            )
        }
        layout.addView(languageSpinner)

        layout.addView(TextView(this).apply {
            text = "\nOtros idiomas que también pueden aparecer (se detectan solos y se traducen igual). " +
                "Marca solo los que de verdad se oigan: cuantos menos, menos se confunde:"
        })
        languages.forEach { (name, code) ->
            val box = CheckBox(this).apply {
                text = name
                isChecked = code == TranslateLanguage.ENGLISH
            }
            otherBoxes[code] = box
            layout.addView(box)
        }

        layout.addView(TextView(this).apply {
            text = "\nCalidad del reconocimiento de voz:"
        })
        sizeSpinner = Spinner(this).apply {
            adapter = ArrayAdapter(
                this@MainActivity,
                android.R.layout.simple_spinner_dropdown_item,
                sizes.map { it.label }
            )
            setSelection(sizes.indexOf(WhisperSize.THAI_ZIPFORMER))
        }
        layout.addView(sizeSpinner)

        status = TextView(this).apply {
            text = "\nLa primera vez se descarga el modelo de voz (conviene usar wifi). Después funciona sin conexión."
        }
        layout.addView(status)

        startButton = Button(this).apply {
            text = "Iniciar subtítulos"
            setOnClickListener { start() }
        }
        layout.addView(startButton)
        layout.addView(Button(this).apply {
            text = "Detener"
            setOnClickListener {
                startService(Intent(this@MainActivity, CaptureService::class.java).setAction(CaptureService.ACTION_STOP))
            }
        })

        setContentView(ScrollView(this).apply { addView(layout) })
    }

    private fun start() {
        // 1) Permiso para dibujar encima de otras apps
        if (!Settings.canDrawOverlays(this)) {
            toast("Activa \"Mostrar sobre otras apps\" para esta app y vuelve a pulsar Iniciar")
            startActivity(
                Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))
            )
            return
        }
        // 2) Audio (y notificaciones en Android 13+)
        if (!hasAudioPermission()) {
            val needed = mutableListOf(Manifest.permission.RECORD_AUDIO)
            if (Build.VERSION.SDK_INT >= 33) needed += Manifest.permission.POST_NOTIFICATIONS
            permissionsLauncher.launch(needed.toTypedArray())
            return
        }
        // 3) Modelo de voz (se descarga solo la primera vez)
        val size = sizes[sizeSpinner.selectedItemPosition]
        if (!modelManager.isInstalled(size)) {
            downloadModel(size)
            return
        }
        // 4) Permiso de captura del sistema
        askForProjection()
    }

    private fun downloadModel(size: WhisperSize) {
        startButton.isEnabled = false
        status.text = "\nDescargando el modelo ${size.id}… no cierres la app."
        lifecycleScope.launch {
            try {
                modelManager.download(size) { progress -> runOnUiThread { status.text = "\n$progress" } }
                status.text = "\nModelo descargado."
                startButton.isEnabled = true
                askForProjection()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                status.text = "\nNo se pudo descargar el modelo: ${e.message}\nComprueba la conexión y vuelve a pulsar Iniciar."
                startButton.isEnabled = true
            }
        }
    }

    private fun askForProjection() {
        val manager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        projectionLauncher.launch(manager.createScreenCaptureIntent())
    }

    private fun hasAudioPermission() =
        ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED

    private fun toast(text: String) = Toast.makeText(this, text, Toast.LENGTH_LONG).show()
}
