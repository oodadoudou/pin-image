package app.pinimage.board

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.view.View
import app.pinimage.R
import app.pinimage.ui.kit.TOUCH_DP
import app.pinimage.ui.kit.dp

/** A board background, shown as itself; the chosen one has a ring. */
class BackgroundDot(context: Context, private val choice: BoardBackground, action: () -> Unit) : View(context) {
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val circle = Path()

    init {
        contentDescription = context.getString(
            when (choice) {
                BoardBackground.White -> R.string.background_white
                BoardBackground.Black -> R.string.background_black
                BoardBackground.Transparent -> R.string.background_transparent
            },
        )
        tooltipText = contentDescription
        isFocusable = true
        setOnClickListener { action() }
    }

    fun choose(chosen: Boolean) {
        isSelected = chosen
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) = setMeasuredDimension(dp(TOUCH_DP), dp(TOUCH_DP))

    override fun onDraw(canvas: Canvas) {
        val x = width / 2f
        val y = height / 2f
        val radius = dp(11).toFloat()
        fill.color = if (choice == BoardBackground.Black) Color.BLACK else Color.WHITE
        canvas.drawCircle(x, y, radius, fill)
        if (choice == BoardBackground.Transparent) {
            circle.rewind()
            circle.addCircle(x, y, radius, Path.Direction.CW)
            canvas.save()
            canvas.clipPath(circle)
            fill.color = Color.LTGRAY
            canvas.drawRect(x - radius, y - radius, x, y, fill)
            canvas.drawRect(x, y, x + radius, y + radius, fill)
            canvas.restore()
        }
        edge.color = context.getColor(R.color.muted)
        edge.strokeWidth = dp(1).toFloat()
        canvas.drawCircle(x, y, radius, edge)
        if (isSelected) {
            edge.color = context.getColor(R.color.accent)
            edge.strokeWidth = dp(2).toFloat()
            canvas.drawCircle(x, y, radius + dp(4), edge)
        }
    }
}
