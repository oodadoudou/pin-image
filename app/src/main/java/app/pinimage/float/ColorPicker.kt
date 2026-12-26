package app.pinimage.float

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.view.View
import app.pinimage.ui.kit.dp

/** The point a colour is taken from, with a ring in that colour around it, wide enough to be seen past a finger. */
class ColorPicker(private val view: View, private val onColor: (Int) -> Unit, private val colorAt: (Float, Float) -> Int?) {
    private var x = 0f
    private var y = 0f
    private var color = Color.TRANSPARENT
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }

    fun point(atX: Float, atY: Float) {
        x = atX.coerceIn(0f, view.width.toFloat())
        y = atY.coerceIn(0f, view.height.toFloat())
        colorAt(x, y)?.let { color = it; onColor(it) }
        view.invalidate()
    }

    fun draw(canvas: Canvas) {
        ring(canvas, Color.WHITE, 30, 12)
        ring(canvas, color, 30, 8)
        ring(canvas, Color.WHITE, 3, 1.5f)
    }

    private fun ring(canvas: Canvas, tint: Int, radius: Int, thickness: Number) {
        paint.color = tint
        paint.strokeWidth = view.dp(thickness).toFloat()
        canvas.drawCircle(x, y, view.dp(radius).toFloat(), paint)
    }
}

/** The picture's own colour around a pixel. Null outside the picture and where it is clear. */
internal fun colorNear(picture: Bitmap, x: Int, y: Int): Int? {
    val area = Rect(x - 1, y - 1, x + 2, y + 2)
    if (!area.intersect(0, 0, picture.width, picture.height)) return null
    val pixels = IntArray(area.width() * area.height())
    picture.getPixels(pixels, 0, area.width(), area.left, area.top, area.width(), area.height())
    return meanColor(pixels)
}
