package app.pinimage.ui.kit

import android.app.Dialog
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import androidx.annotation.ColorRes
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import app.pinimage.R

/** The controls shared by everything drawn with Views: the pin toolbar, the board, the editor and the screenshot button. */
const val TOUCH_DP = 44

fun Context.dp(value: Number): Int = (value.toFloat() * resources.displayMetrics.density).toInt()

fun View.dp(value: Number): Int = context.dp(value)

fun roundRect(color: Int, radius: Float, stroke: Int = 0, strokeColor: Int = 0): GradientDrawable = GradientDrawable().apply {
    cornerRadius = radius
    setColor(color)
    if (stroke > 0) setStroke(stroke, strokeColor)
}

/** The raised surface of a menu or toolbar that floats over other apps. */
fun View.asPanel(radiusDp: Int = 12) {
    background = roundRect(context.getColor(R.color.surface), dp(radiusDp).toFloat(), dp(1), context.getColor(R.color.border))
    elevation = dp(5).toFloat()
}

private fun pressable(context: Context, base: Drawable?): Drawable = RippleDrawable(
    ColorStateList.valueOf(context.getColor(R.color.shade)),
    base,
    roundRect(Color.WHITE, context.dp(8).toFloat()),
)

/** An icon with a full-size touch area; its name shows on hover and long press. */
class IconControl(
    context: Context,
    @DrawableRes icon: Int,
    @StringRes label: Int,
    @ColorRes private val tint: Int = R.color.icon,
    private val filled: Boolean = false,
    action: () -> Unit,
) : ImageButton(context) {
    init {
        scaleType = ScaleType.CENTER
        setPadding(0, 0, 0, 0)
        show(icon, label)
        paint(false)
        setOnClickListener { action() }
    }

    fun show(@DrawableRes icon: Int, @StringRes label: Int) {
        setImageResource(icon)
        contentDescription = context.getString(label)
        tooltipText = contentDescription
    }

    fun paint(on: Boolean) {
        isSelected = on
        val base = when {
            filled -> roundRect(context.getColor(R.color.accent), dp(8).toFloat())
            on -> roundRect(context.getColor(R.color.selected), dp(8).toFloat())
            else -> null
        }
        background = pressable(context, base)
        imageTintList = ColorStateList.valueOf(context.getColor(if (filled) R.color.on_accent else if (on) R.color.accent else tint))
    }

    override fun setEnabled(enabled: Boolean) {
        super.setEnabled(enabled)
        alpha = if (enabled) 1f else 0.3f
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) = setMeasuredDimension(dp(TOUCH_DP), dp(TOUCH_DP))
}

/** One of a few choices, underlined when chosen. */
class ChoiceText(context: Context, label: CharSequence, action: () -> Unit) : TextView(context) {
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = context.getColor(R.color.text) }

    init {
        text = label
        gravity = Gravity.CENTER
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        setPadding(dp(10), 0, dp(10), 0)
        minimumHeight = dp(TOUCH_DP)
        minimumWidth = dp(TOUCH_DP)
        background = pressable(context, ColorDrawable(Color.TRANSPARENT))
        isClickable = true
        isFocusable = true
        setOnClickListener { action() }
        choose(false)
    }

    fun choose(chosen: Boolean) {
        isSelected = chosen
        setTextColor(context.getColor(if (chosen) R.color.text else R.color.muted))
        typeface = if (chosen) Typeface.create(Typeface.DEFAULT, 600, false) else Typeface.DEFAULT
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (!isSelected) return
        val half = paint.measureText(text.toString()) / 2f
        val top = height / 2f + dp(14)
        canvas.drawRoundRect(width / 2f - half, top, width / 2f + half, top + dp(2), dp(1).toFloat(), dp(1).toFloat(), line)
    }
}

/** A name, a slider and its value on one line. */
class SliderRow(
    context: Context,
    label: CharSequence?,
    private val range: IntRange,
    value: Int,
    private val format: (Int) -> String,
    private val onStart: () -> Unit = {},
    private val onStop: (Int) -> Unit = {},
    private val onChange: (Int) -> Unit,
) : LinearLayout(context) {
    private val shown = TextView(context).apply {
        gravity = Gravity.END
        setTextColor(context.getColor(R.color.muted))
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
    }
    private val bar = SeekBar(context).apply {
        max = range.last - range.first
        minimumHeight = dp(TOUCH_DP)
        splitTrack = false
        val accent = ColorStateList.valueOf(context.getColor(R.color.accent))
        progressTintList = accent
        thumbTintList = accent
        progressBackgroundTintList = ColorStateList.valueOf(context.getColor(R.color.muted))
        setPadding(dp(14), 0, dp(14), 0)
    }

    init {
        gravity = Gravity.CENTER_VERTICAL
        setPadding(0, 0, dp(10), 0)
        if (label != null) {
            addView(TextView(context).apply {
                text = label
                setTextColor(context.getColor(R.color.text))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            })
        }
        addView(bar, LayoutParams(0, dp(TOUCH_DP), 1f))
        addView(shown, LayoutParams(dp(44), LayoutParams.WRAP_CONTENT))
        set(value)
        bar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onStartTrackingTouch(seekBar: SeekBar) = onStart()
            override fun onStopTrackingTouch(seekBar: SeekBar) = onStop(seekBar.progress + range.first)
            override fun onProgressChanged(seekBar: SeekBar, progress: Int, fromUser: Boolean) {
                shown.text = format(progress + range.first)
                if (fromUser) onChange(progress + range.first)
            }
        })
    }

    fun set(value: Int) {
        val inside = value.coerceIn(range)
        bar.progress = inside - range.first
        shown.text = format(inside)
    }
}

/** A question with a safe answer and one that loses something. */
fun Context.askBeforeLosing(@StringRes title: Int, @StringRes keep: Int, @StringRes lose: Int, onLose: () -> Unit) {
    val dialog = Dialog(this)
    fun answer(@StringRes label: Int, @ColorRes tint: Int, action: () -> Unit) = TextView(this).apply {
        setText(label)
        gravity = Gravity.CENTER
        setTextColor(context.getColor(tint))
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
        typeface = Typeface.create(Typeface.DEFAULT, 500, false)
        minimumHeight = dp(TOUCH_DP)
        setPadding(dp(14), 0, dp(14), 0)
        background = pressable(context, ColorDrawable(Color.TRANSPARENT))
        setOnClickListener { dialog.dismiss(); action() }
    }
    val content = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        asPanel()
        setPadding(dp(20), dp(20), dp(8), dp(8))
        addView(TextView(context).apply {
            setText(title)
            setTextColor(context.getColor(R.color.text))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
            typeface = Typeface.create(Typeface.DEFAULT, 600, false)
            setPadding(0, 0, dp(12), dp(16))
        })
        addView(LinearLayout(context).apply {
            gravity = Gravity.END
            addView(answer(keep, R.color.icon) {})
            addView(answer(lose, R.color.danger, onLose))
        })
    }
    dialog.setContentView(content)
    dialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
    dialog.window?.setLayout(minOf(dp(320), resources.displayMetrics.widthPixels - dp(32)), ViewGroup.LayoutParams.WRAP_CONTENT)
    dialog.show()
}

/** A thin gap between groups of controls. */
class GroupGap(context: Context, private val sizeDp: Int = 12) : View(context) {
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) = setMeasuredDimension(dp(sizeDp), dp(1))
}

data class Cell(val width: Int, val gap: Boolean = false)

/** Which cells go on which line. Groups stay together where they can, so a line never holds one stray control of another group. */
fun breakLines(cells: List<Cell>, room: Int): List<List<Int>> {
    val groups = cells.indices.fold(listOf(emptyList<Int>())) { done, index ->
        if (cells[index].gap) done.plusElement(listOf(index)) else done.dropLast(1).plusElement(done.last() + index)
    }.filter { it.isNotEmpty() }
    fun width(line: List<Int>) = line.sumOf { cells[it].width }
    return groups.fold(emptyList<List<Int>>()) { lines, group ->
        val last = lines.lastOrNull()
        if (last != null && width(last) + width(group) <= room) return@fold lines.dropLast(1).plusElement(last + group)
        val alone = group.filterNot { cells[it].gap }
        lines + alone.fold(emptyList<List<Int>>()) { rows, index ->
            val row = rows.lastOrNull()
            if (row != null && width(row) + cells[index].width <= room) rows.dropLast(1).plusElement(row + index) else rows.plusElement(listOf(index))
        }
    }
}

/** Lays controls out in a row and continues on the next line when the width runs out. */
class WrapRow(context: Context, private val centered: Boolean = false) : ViewGroup(context) {
    private data class Line(val views: List<View>, val width: Int, val height: Int)

    private var lines: List<Line> = emptyList()

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val room = if (MeasureSpec.getMode(widthMeasureSpec) == MeasureSpec.UNSPECIFIED) Int.MAX_VALUE
        else MeasureSpec.getSize(widthMeasureSpec) - paddingLeft - paddingRight
        val visible = (0 until childCount).map(::getChildAt).filter { it.visibility != GONE }
        visible.forEach { it.measure(getChildMeasureSpec(widthMeasureSpec, paddingLeft + paddingRight, it.layoutParams.width), getChildMeasureSpec(heightMeasureSpec, 0, it.layoutParams.height)) }
        lines = breakLines(visible.map { Cell(it.measuredWidth, gap = it is GroupGap) }, room)
            .map { line -> line.map(visible::get) }
            .map { views -> Line(views, views.sumOf { it.measuredWidth }, views.maxOf { it.measuredHeight }) }
        setMeasuredDimension(
            resolveSize((lines.maxOfOrNull { it.width } ?: 0) + paddingLeft + paddingRight, widthMeasureSpec),
            resolveSize(lines.sumOf { it.height } + paddingTop + paddingBottom, heightMeasureSpec),
        )
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        var y = paddingTop
        lines.forEach { line ->
            var x = if (centered) (width - line.width) / 2 else paddingLeft
            line.views.forEach { view ->
                val top = y + (line.height - view.measuredHeight) / 2
                view.layout(x, top, x + view.measuredWidth, top + view.measuredHeight)
                x += view.measuredWidth
            }
            y += line.height
        }
    }
}
