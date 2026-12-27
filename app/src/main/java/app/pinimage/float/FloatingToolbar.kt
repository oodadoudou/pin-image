package app.pinimage.float

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.PixelFormat
import android.graphics.Rect
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import app.pinimage.R
import app.pinimage.ui.kit.ChoiceText
import app.pinimage.ui.kit.GroupGap
import app.pinimage.ui.kit.IconControl
import app.pinimage.ui.kit.SliderRow
import app.pinimage.ui.kit.TOUCH_DP
import app.pinimage.ui.kit.WrapRow
import app.pinimage.ui.kit.asPanel
import app.pinimage.ui.kit.dp
import app.pinimage.ui.kit.roundRect
import kotlin.math.roundToInt

/** The controls of one pin, in a window of their own beside it: they stay complete however small the pin is. */
@SuppressLint("ViewConstructor")
class FloatingToolbar(context: Context, private val pin: FloatingItemView) : FrameLayout(context) {
    private enum class Panel { Look, Pages, Reading, Color }

    private val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val params = WindowManager.LayoutParams(
        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
        PixelFormat.TRANSLUCENT,
    ).apply { gravity = Gravity.TOP or Gravity.START }

    private val row = WrapRow(context, centered = true)
    private val panel = FrameLayout(context)
    private val panelSize = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
    private val content = LinearLayout(context)
    private var open: Panel? = null
    private var shown = false
    private val panelControls = mutableMapOf<Panel, IconControl>()
    private lateinit var lock: IconControl

    init {
        val shadowRoom = dp(6)
        setPadding(shadowRoom, shadowRoom, shadowRoom, shadowRoom)
        clipToPadding = false
        content.apply {
            orientation = LinearLayout.VERTICAL
            asPanel()
            setPadding(dp(4), dp(4), dp(4), dp(4))
            addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            addView(panel, panelSize)
        }
        addView(content, LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        panel.visibility = GONE
        buildRow()
    }

    private fun buildRow() {
        lock = add(R.drawable.ic_lock_open, R.string.lock) {
            val next = when (pin.originalItem.state) {
                LockState.Unlocked -> LockState.FrameLocked
                LockState.FrameLocked -> LockState.FullyLocked
                LockState.FullyLocked -> LockState.Unlocked
            }
            pin.callbacks.onItemUpdated(pin, pin.currentItem.copy(state = next))
            if (next != LockState.Unlocked && pin.editMode == FloatingItemView.EditMode.FrameEdit) {
                pin.setEditMode(FloatingItemView.EditMode.View, keepToolbar = true)
            }
            bindLock(next)
        }
        add(R.drawable.ic_through, R.string.through) { pin.setPassThrough(true) }
        addPanel(Panel.Look, R.drawable.ic_opacity, R.string.look)
        if (pin.isPdf) addPanel(Panel.Pages, R.drawable.ic_pages, R.string.pages)
        if (pin.isEpub) addPanel(Panel.Reading, R.drawable.ic_text_size, R.string.reading)
        if (!pin.isEpub) add(R.drawable.ic_rotate_right, R.string.rotate) { pin.rotateContentClockwise() }
        if (pin.isImage) {
            addSwitch(R.drawable.ic_flip_h, R.string.mirror, pin.originalItem.display.mirrored, pin::toggleMirror)
            addSwitch(R.drawable.ic_grey, R.string.grey, pin.originalItem.display.grey, pin::toggleGrey)
            addPanel(Panel.Color, R.drawable.ic_pick, R.string.pick_color)
        }
        add(R.drawable.ic_fit, R.string.fit_content) { pin.fitContentToFrameAndPersist() }
        row.addView(GroupGap(context))
        if (pin.isImage) add(R.drawable.ic_crop, R.string.edit) { pin.hideToolbar(); pin.callbacks.onEdit(pin) }
        add(R.drawable.ic_replace, R.string.replace) { pin.hideToolbar(); pin.callbacks.onReplace(pin) }
        add(R.drawable.ic_copy, R.string.copy) { pin.callbacks.onDuplicate(pin) }
        if (pin.isImage) add(R.drawable.ic_save, R.string.save) { pin.callbacks.onSave(pin) }
        row.addView(GroupGap(context))
        add(R.drawable.ic_front, R.string.front) { pin.callbacks.onBringToFront(pin) }
        add(R.drawable.ic_back, R.string.back) { pin.callbacks.onSendToBack(pin) }
        add(R.drawable.ic_eye_off, R.string.hide) { pin.hideToolbar(); pin.callbacks.onHide(pin) }
        add(R.drawable.ic_close, R.string.close) { pin.hideToolbar(); pin.callbacks.onClose(pin) }
        bindLock(pin.originalItem.state)
    }

    private fun add(@DrawableRes icon: Int, @StringRes label: Int, action: () -> Unit): IconControl =
        IconControl(context, icon, label, action = action).also(row::addView)

    private fun addSwitch(@DrawableRes icon: Int, @StringRes label: Int, on: Boolean, toggle: () -> Boolean) {
        lateinit var control: IconControl
        control = add(icon, label) { control.paint(toggle()) }
        control.paint(on)
    }

    private fun addPanel(kind: Panel, @DrawableRes icon: Int, @StringRes label: Int) {
        panelControls[kind] = add(icon, label) { toggle(kind) }
    }

    fun bindLock(state: LockState) {
        when (state) {
            LockState.Unlocked -> lock.show(R.drawable.ic_lock_open, R.string.lock)
            LockState.FrameLocked -> lock.show(R.drawable.ic_lock_frame, R.string.frame_lock)
            LockState.FullyLocked -> lock.show(R.drawable.ic_lock, R.string.full_lock)
        }
        lock.paint(state != LockState.Unlocked)
    }

    // --- panels: they open inside the toolbar, beside its icons ---

    private fun toggle(kind: Panel) {
        val next = kind.takeIf { it != open }
        closePanel()
        open = next
        if (next != null) {
            panel.addView(contentOf(next))
            panel.visibility = VISIBLE
        }
        panelControls.forEach { (key, control) -> control.paint(key == next) }
        place()
    }

    private fun closePanel() {
        open = null
        panel.removeAllViews()
        panel.visibility = GONE
        panelControls.values.forEach { it.paint(false) }
        setTyping(false)
        pin.stopPicking()
    }

    private fun percent(value: Int) = context.getString(R.string.percent_value, value)

    private fun contentOf(kind: Panel): View = when (kind) {
        Panel.Look -> LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(SliderRow(
                context, context.getString(R.string.opacity), 20..100, (pin.currentOpacity() * 100).roundToInt(), ::percent,
                onStop = { pin.setOpacity(it / 100f) },
            ) { pin.previewOpacity(it / 100f) }.inset())
            addView(borderChoices())
        }
        Panel.Color -> ColorPanel(context).also { pin.startPicking(it::show) }
        Panel.Pages -> pageControls()
        Panel.Reading -> LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(SliderRow(context, context.getString(R.string.font_size), 70..200, pin.epubTextZoom(), ::percent) { pin.setEpubTextZoom(it) }.inset())
            addView(SliderRow(context, context.getString(R.string.progress), 0..100, pin.epubProgressPercent(), ::percent, onStop = pin::jumpToEpubProgress) {}.inset())
        }
    }

    private fun View.inset() = apply { setPadding(dp(12), 0, dp(10), 0) }

    private fun borderChoices() = WrapRow(context, centered = true).apply {
        val choices = mutableListOf<Pair<PinBorderStyle, ChoiceText>>()
        listOf(
            PinBorderStyle.None to R.string.border_none,
            PinBorderStyle.Hairline to R.string.border_hairline,
            PinBorderStyle.Outline to R.string.border_outline,
            PinBorderStyle.SoftShadow to R.string.border_shadow,
            PinBorderStyle.Card to R.string.border_card,
        ).forEach { (style, label) ->
            val choice = ChoiceText(context, context.getString(label)) {
                pin.setBorderStyle(style)
                choices.forEach { (key, text) -> text.choose(key == style) }
            }
            choice.choose(style == pin.originalItem.display.borderStyle)
            choices += style to choice
            addView(choice)
        }
    }

    private fun pageControls(): View {
        val total = pin.pdfPageCount().coerceAtLeast(1)
        lateinit var slider: SliderRow
        val field = EditText(context).apply {
            inputType = InputType.TYPE_CLASS_NUMBER
            imeOptions = EditorInfo.IME_ACTION_GO or EditorInfo.IME_FLAG_NO_EXTRACT_UI
            setText(pin.currentPdfPage().toString())
            contentDescription = context.getString(R.string.pages)
            gravity = Gravity.CENTER
            setSingleLine(true)
            setSelectAllOnFocus(true)
            setTextColor(context.getColor(R.color.text))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setPadding(dp(4), 0, dp(4), 0)
            background = roundRect(context.getColor(R.color.background), dp(8).toFloat(), dp(1), context.getColor(R.color.field))
            setOnTouchListener { _, event ->
                if (event.actionMasked == MotionEvent.ACTION_DOWN) setTyping(true)
                false
            }
            setOnEditorActionListener { view, _, _ ->
                val page = view.text.toString().toIntOrNull()?.coerceIn(1, total) ?: pin.currentPdfPage()
                setText(page.toString())
                slider.set(page)
                pin.jumpToPdfPage(page)
                setTyping(false)
                true
            }
        }
        slider = SliderRow(context, null, 1..total, pin.currentPdfPage(), { "/ $total" }, onStop = pin::jumpToPdfPage) { field.setText(it.toString()) }
        return LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(4), 0, 0, 0)
            addView(slider, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(field, 0, LinearLayout.LayoutParams(dp(56), dp(TOUCH_DP - 8)))
        }
    }

    /** The window takes the keyboard only while a page number is being typed. */
    private fun setTyping(typing: Boolean) {
        val flags = if (typing) params.flags and WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE.inv() or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
        else params.flags or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
        if (!typing) {
            (context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(windowToken, 0)
            findFocus()?.clearFocus()
        }
        if (flags == params.flags) return
        params.flags = flags
        if (shown) wm.updateViewLayout(this, params)
    }

    // --- the window ---

    val isOpen: Boolean get() = shown

    fun show() {
        if (!shown) {
            place()
            wm.addView(this, params)
            shown = true
        } else place()
    }

    fun hide() {
        if (!shown) return
        closePanel()
        wm.removeView(this)
        shown = false
    }

    /** Pins that were just moved to the front must not cover their own controls. */
    fun raise() {
        if (!shown) return
        wm.removeView(this)
        wm.addView(this, params)
    }

    /** Follows the pin; also called after a panel opened or closed. */
    fun place() {
        val pinParams = pin.layoutParams as? WindowManager.LayoutParams ?: return
        val screen = Rect().also(pin::getWindowVisibleDisplayFrame)
        measure(
            MeasureSpec.makeMeasureSpec(screen.width(), MeasureSpec.AT_MOST),
            MeasureSpec.makeMeasureSpec(screen.height(), MeasureSpec.AT_MOST),
        )
        val panelHeight = if (open == null) 0 else panel.measuredHeight
        val barHeight = measuredHeight - panelHeight
        val (x, y) = placeToolbar(
            Box(pinParams.x, pinParams.y, pinParams.width, pinParams.height), measuredWidth, barHeight, screen.width(), screen.height(),
        )
        val (top, under) = growToolbar(y, barHeight, panelHeight, pinParams.y, screen.height())
        val order = if (under) 1 else 0
        if (content.indexOfChild(panel) != order) {
            content.removeView(panel)
            content.addView(panel, order, panelSize)
        }
        params.x = x
        params.y = top
        params.width = measuredWidth
        params.height = measuredHeight
        if (shown) wm.updateViewLayout(this, params)
    }

    fun contains(rawX: Float, rawY: Float): Boolean {
        if (!shown) return false
        val at = IntArray(2).also(::getLocationOnScreen)
        return rawX >= at[0] && rawX < at[0] + width && rawY >= at[1] && rawY < at[1] + height
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        val handled = super.dispatchTouchEvent(event)
        if (shown) pin.keepToolbar()
        return handled
    }
}
