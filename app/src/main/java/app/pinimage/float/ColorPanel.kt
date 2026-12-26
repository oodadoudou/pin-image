package app.pinimage.float

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Typeface
import android.os.Build
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import app.pinimage.R
import app.pinimage.ui.kit.IconControl
import app.pinimage.ui.kit.dp
import app.pinimage.ui.kit.roundRect

/** The colour under the finger, in the numbers a drawing app takes. */
class ColorPanel(context: Context) : LinearLayout(context) {
    private var color = 0
    private val swatch = View(context)
    private val hex = line(15f, R.color.text).apply { typeface = Typeface.create(Typeface.MONOSPACE, 600, false) }
    private val hsv = line(13f, R.color.muted)

    init {
        gravity = Gravity.CENTER
        setPadding(dp(12), dp(6), dp(4), dp(6))
        addView(swatch, LayoutParams(dp(40), dp(40)))
        addView(hex, LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = dp(12) })
        addView(hsv, LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = dp(12) })
        addView(IconControl(context, R.drawable.ic_copy, R.string.copy_color) { copy() })
    }

    fun show(picked: Int) {
        color = picked
        swatch.background = roundRect(picked, dp(8).toFloat(), dp(1), context.getColor(R.color.border))
        hex.text = hexOf(picked)
        val (h, s, v) = hsvOf(picked)
        hsv.text = context.getString(R.string.hsv_value, h, s, v)
    }

    private fun copy() {
        val text = hexOf(color)
        (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText(text, text))
        // Newer versions of Android show the copied text themselves.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) Toast.makeText(context, R.string.copied, Toast.LENGTH_SHORT).show()
    }

    private fun line(size: Float, tint: Int) = TextView(context).apply {
        setTextColor(context.getColor(tint))
        setTextSize(TypedValue.COMPLEX_UNIT_SP, size)
        fontFeatureSettings = "tnum"
        // Wide enough for any number, so that nothing moves under the finger.
        minWidth = dp(if (tint == R.color.text) 72 else 136)
    }
}
