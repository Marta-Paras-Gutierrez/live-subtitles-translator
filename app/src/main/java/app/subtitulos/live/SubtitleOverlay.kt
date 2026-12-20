package app.subtitulos.live

import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.WindowManager
import android.widget.TextView

/** Ventanita flotante con el subtítulo. Se puede arrastrar con el dedo. */
class SubtitleOverlay(private val context: Context) {

    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private var textView: TextView? = null
    private lateinit var params: WindowManager.LayoutParams

    fun show() {
        if (textView != null) return

        val view = TextView(context).apply {
            setTextColor(Color.WHITE)
            textSize = 18f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setPadding(32, 16, 32, 16)
            background = GradientDrawable().apply {
                setColor(Color.argb(170, 0, 0, 0))
                cornerRadius = 24f
            }
            text = "Subtítulos listos"
        }

        params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            y = 220
        }

        var startY = 0
        var touchY = 0f
        view.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    startY = params.y
                    touchY = event.rawY
                }
                MotionEvent.ACTION_MOVE -> {
                    // Con gravedad inferior, y crece hacia arriba
                    params.y = startY - (event.rawY - touchY).toInt()
                    windowManager.updateViewLayout(view, params)
                }
            }
            true
        }

        windowManager.addView(view, params)
        textView = view
    }

    /** Debe llamarse desde el hilo principal. */
    fun setText(text: String, original: String? = null) {
        val view = textView ?: return
        if (original.isNullOrEmpty()) {
            view.text = text
        } else {
            // Modo de prueba: debajo de la traducción, en pequeño y gris, el texto que entendió Whisper
            val builder = android.text.SpannableStringBuilder(text)
            val start = builder.length
            builder.append("\n").append(original)
            builder.setSpan(
                android.text.style.RelativeSizeSpan(0.7f), start, builder.length,
                android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
            )
            builder.setSpan(
                android.text.style.ForegroundColorSpan(Color.LTGRAY), start, builder.length,
                android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
            )
            view.text = builder
        }
        // Sin texto no dejamos un cuadro vacío que tape el vídeo ni que robe los toques
        val empty = text.isEmpty()
        view.visibility = if (empty) android.view.View.INVISIBLE else android.view.View.VISIBLE
        val base = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
        params.flags = if (empty) base or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE else base
        windowManager.updateViewLayout(view, params)
    }

    fun hide() {
        textView?.let { windowManager.removeView(it) }
        textView = null
    }
}
