package app.pinimage.edit

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Matrix
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.view.Gravity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import app.pinimage.float.FloatController
import app.pinimage.util.BitmapLoader
import app.pinimage.R
import app.pinimage.ui.kit.ChoiceText
import app.pinimage.ui.kit.GroupGap
import app.pinimage.ui.kit.IconControl
import app.pinimage.ui.kit.SliderRow
import app.pinimage.ui.kit.TOUCH_DP
import app.pinimage.ui.kit.WrapRow
import app.pinimage.ui.kit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.FileOutputStream

class EditActivity : Activity() {

    private lateinit var cropView: CropView
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private var source: Bitmap? = null
    private var current: Bitmap? = null // transformed, unfiltered base
    private var preview: Bitmap? = null
    private var adjustments = FilterAdjustments()
    private var renderJob: Job? = null
    private var renderVersion = 0
    private var cropOutdated = false
    private val retiredBitmaps = mutableListOf<Bitmap>()
    private val history = ArrayDeque<EditorState>()
    private var pendingRotation = 0
    private var flipH = false
    private var flipV = false
    private var sourceUri: String? = null
    private var itemId: String? = null

    private data class EditorState(val rotation: Int, val flipH: Boolean, val flipV: Boolean, val filter: FilterAdjustments)
    private enum class Parameter(val label: Int, val positiveOnly: Boolean = false) {
        Lightness(R.string.filter_lightness), Brightness(R.string.filter_brightness), Highlights(R.string.filter_highlights),
        Shadows(R.string.filter_shadows), Contrast(R.string.filter_contrast), Saturation(R.string.filter_saturation),
        Vibrance(R.string.filter_vibrance), Warmth(R.string.filter_warmth), Tint(R.string.filter_tint),
        Sharpness(R.string.filter_sharpness, true), Clarity(R.string.filter_clarity), Glow(R.string.filter_glow, true),
        LoFi(R.string.filter_lofi, true),
    }
    private var selectedParameter = Parameter.Lightness
    private lateinit var undoButton: IconControl
    private lateinit var parameterRow: FrameLayout
    private var modes: Map<Mode, Pair<ChoiceText, View>> = emptyMap()
    private var ratios: Map<Float, ChoiceText> = emptyMap()
    private var presets: Map<FilterPreset, ChoiceText> = emptyMap()
    private var parameters: Map<Parameter, ChoiceText> = emptyMap()
    private var saving = false

    private enum class Mode(val label: Int) { Crop(R.string.mode_crop), Filter(R.string.mode_filter), Adjust(R.string.mode_adjust) }

    /** The editor is dark in both modes: colours are judged against a neutral surround. */
    override fun attachBaseContext(newBase: Context) {
        val night = Configuration(newBase.resources.configuration).apply {
            uiMode = (uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or Configuration.UI_MODE_NIGHT_YES
        }
        super.attachBaseContext(newBase.createConfigurationContext(night))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        (application as app.pinimage.PinImageApp).container.updater.workOpened()
        sourceUri = intent.getStringExtra(EXTRA_URI)
        itemId = intent.getStringExtra(EXTRA_ITEM_ID)

        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }
        cropView = CropView(this)
        val wide = ViewGroup.LayoutParams.MATCH_PARENT
        val wrap = ViewGroup.LayoutParams.WRAP_CONTENT
        root.addView(titleBar(), LinearLayout.LayoutParams(wide, wrap))
        root.addView(cropView, LinearLayout.LayoutParams(wide, 0, 1f))
        root.addView(toolArea(), LinearLayout.LayoutParams(wide, wrap))
        setContentView(root)

        openMode(Mode.Crop)
        chooseAspect(0f)
        syncControls()
        load()
    }

    override fun onStart() {
        super.onStart()
        FloatController.coverPins(true)
    }

    override fun onStop() {
        FloatController.coverPins(false)
        super.onStop()
    }

    private fun titleBar() = LinearLayout(this).apply {
        setPadding(dp(8), dp(6), dp(8), dp(6))
        undoButton = IconControl(context, R.drawable.ic_undo, R.string.undo) { undo() }
        addView(IconControl(context, R.drawable.ic_close, R.string.cancel) { finish() })
        addView(View(context), LinearLayout.LayoutParams(0, 1, 1f))
        addView(undoButton)
        addView(IconControl(context, R.drawable.ic_reset, R.string.reset) { reset() })
        addView(View(context), LinearLayout.LayoutParams(0, 1, 1f))
        addView(IconControl(context, R.drawable.ic_check, R.string.done, filled = true) { applyAndFinish() })
    }

    private fun toolArea() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(0, dp(4), 0, dp(6))
        val wide = ViewGroup.LayoutParams.MATCH_PARENT
        val wrap = ViewGroup.LayoutParams.WRAP_CONTENT
        val panels = mapOf(Mode.Crop to cropTools(), Mode.Filter to filterTools(), Mode.Adjust to adjustTools())
        // Every panel keeps its place, so the picture stays still when the mode changes.
        addView(FrameLayout(context).apply {
            panels.values.forEach { addView(it, FrameLayout.LayoutParams(wide, wrap, Gravity.CENTER)) }
        }, LinearLayout.LayoutParams(wide, wrap))
        addView(WrapRow(context, centered = true).apply {
            Mode.entries.forEach { mode ->
                val tab = ChoiceText(context, getString(mode.label)) { openMode(mode) }
                modes = modes + (mode to (tab to panels.getValue(mode)))
                addView(tab)
            }
        }, LinearLayout.LayoutParams(wide, wrap))
    }

    private fun cropTools() = WrapRow(this, centered = true).apply {
        setPadding(dp(8), 0, dp(8), 0)
        listOf(0f to getString(R.string.free), 1f to "1:1", 4f / 3f to "4:3", 3f / 4f to "3:4", 16f / 9f to "16:9").forEach { (ratio, label) ->
            val choice = ChoiceText(context, label) { chooseAspect(ratio) }
            ratios = ratios + (ratio to choice)
            addView(choice)
        }
        addView(GroupGap(context))
        fun tool(icon: Int, label: Int, action: () -> Unit) = addView(IconControl(context, icon, label) { pushHistory(); action(); syncControls() })
        tool(R.drawable.ic_rotate_left, R.string.rotate_left) { rotate(-90f) }
        tool(R.drawable.ic_rotate_right, R.string.rotate_right) { rotate(90f) }
        tool(R.drawable.ic_flip_h, R.string.flip_horizontal) { flipH = !flipH; applyTransform() }
        tool(R.drawable.ic_flip_v, R.string.flip_vertical) { flipV = !flipV; applyTransform() }
    }

    private fun filterTools() = scrollRow { row ->
        PhotoFilters.presets.forEach { preset ->
            val choice = ChoiceText(this, getString(preset.name)) {
                pushHistory()
                adjustments = preset.adjustments
                syncControls()
                renderFilter()
            }
            presets = presets + (preset to choice)
            row.addView(choice)
        }
    }

    private fun adjustTools() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        parameterRow = FrameLayout(context)
        addView(parameterRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(TOUCH_DP)))
        addView(scrollRow { row ->
            Parameter.entries.forEach { parameter ->
                val choice = ChoiceText(context, getString(parameter.label)) { selectedParameter = parameter; syncControls() }
                parameters = parameters + (parameter to choice)
                row.addView(choice)
            }
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }

    private fun scrollRow(build: (LinearLayout) -> Unit) = HorizontalScrollView(this).apply {
        isHorizontalScrollBarEnabled = false
        isFillViewport = true
        addView(LinearLayout(context).apply {
            gravity = Gravity.CENTER
            setPadding(dp(8), 0, dp(8), 0)
            build(this)
        })
    }

    private fun openMode(mode: Mode) = modes.forEach { (each, views) ->
        views.first.choose(each == mode)
        views.second.visibility = if (each == mode) View.VISIBLE else View.INVISIBLE
    }

    private fun chooseAspect(ratio: Float) {
        ratios.forEach { (each, choice) -> choice.choose(each == ratio) }
        cropView.setAspect(ratio)
    }

    private fun load() {
        val uri = sourceUri ?: return finish()
        scope.launch {
            val bmp = withContext(Dispatchers.IO) { BitmapLoader.load(this@EditActivity, uri) }
            if (bmp == null) {
                finish(); return@launch
            }
            source = bmp
            current = bmp
            renderFilter()
        }
    }

    private fun reset() {
        pushHistory()
        pendingRotation = 0
        flipH = false
        flipV = false
        adjustments = FilterAdjustments()
        val src = source ?: return
        current?.takeIf { it !== src }?.let(retiredBitmaps::add)
        current = src
        syncControls()
        renderFilter(resetCrop = true)
    }

    private fun rotate(degrees: Float) {
        pendingRotation += degrees.toInt()
        applyTransform()
    }

    private fun applyTransform() {
        val src = source ?: return
        val matrix = Matrix()
        matrix.postScale(if (flipH) -1f else 1f, if (flipV) -1f else 1f)
        matrix.postRotate(pendingRotation.toFloat())
        val transformed = Bitmap.createBitmap(src, 0, 0, src.width, src.height, matrix, true)
        current?.takeIf { it !== src }?.let(retiredBitmaps::add)
        current = transformed
        renderFilter(resetCrop = true)
    }

    private fun pushHistory() {
        val state = EditorState(pendingRotation, flipH, flipV, adjustments)
        if (history.lastOrNull() != state) history.addLast(state)
        while (history.size > 30) history.removeFirst()
    }

    private fun undo() {
        val now = EditorState(pendingRotation, flipH, flipV, adjustments)
        val state = generateSequence { history.removeLastOrNull() }.firstOrNull { it != now }
        if (state == null) return syncControls()
        val turned = state.copy(filter = now.filter) != now
        pendingRotation = state.rotation; flipH = state.flipH; flipV = state.flipV; adjustments = state.filter
        syncControls()
        // Taking back a filter leaves the crop alone.
        if (turned) applyTransform() else renderFilter()
    }

    private fun renderFilter(debounce: Boolean = false, resetCrop: Boolean = false) {
        val base = current ?: return
        val values = adjustments
        // Stays set until a preview is shown, also when the next change overtakes this one.
        if (resetCrop) cropOutdated = true
        val version = ++renderVersion
        renderJob?.cancel()
        renderJob = scope.launch {
            if (debounce) delay(90)
            val rendered = withContext(Dispatchers.Default) { PhotoFilterRenderer.apply(base, values) }
            if (version != renderVersion) { rendered.recycle(); return@launch }
            preview?.takeIf { it !== base && it !== rendered }?.recycle()
            preview = rendered
            cropView.setImage(rendered, cropOutdated)
            cropOutdated = false
        }
    }

    private fun syncControls() {
        undoButton.isEnabled = history.isNotEmpty()
        presets.forEach { (preset, choice) -> choice.choose(preset.adjustments == adjustments) }
        parameters.forEach { (parameter, choice) -> choice.choose(parameter == selectedParameter) }
        val parameter = selectedParameter
        val slider = SliderRow(
            this,
            label = null,
            range = if (parameter.positiveOnly) 0..100 else -100..100,
            value = getParameter(adjustments, parameter),
            format = { it.toString() },
            onStart = { pushHistory(); undoButton.isEnabled = true },
            onChange = { value ->
                adjustments = setParameter(adjustments, parameter, value)
                presets.forEach { (preset, choice) -> choice.choose(preset.adjustments == adjustments) }
                renderFilter(debounce = true)
            },
        )
        parameterRow.removeAllViews()
        parameterRow.addView(slider, FrameLayout.LayoutParams(minOf(dp(480), resources.displayMetrics.widthPixels - dp(24)), dp(TOUCH_DP), Gravity.CENTER))
    }

    private fun getParameter(a: FilterAdjustments, p: Parameter) = when (p) {
        Parameter.Lightness -> a.lightness; Parameter.Brightness -> a.brightness; Parameter.Highlights -> a.highlights
        Parameter.Shadows -> a.shadows; Parameter.Contrast -> a.contrast; Parameter.Saturation -> a.saturation
        Parameter.Vibrance -> a.vibrance; Parameter.Warmth -> a.warmth; Parameter.Tint -> a.tint
        Parameter.Sharpness -> a.sharpness; Parameter.Clarity -> a.clarity; Parameter.Glow -> a.glow; Parameter.LoFi -> a.loFi
    }

    private fun setParameter(a: FilterAdjustments, p: Parameter, v: Int) = when (p) {
        Parameter.Lightness -> a.copy(lightness = v); Parameter.Brightness -> a.copy(brightness = v)
        Parameter.Highlights -> a.copy(highlights = v); Parameter.Shadows -> a.copy(shadows = v)
        Parameter.Contrast -> a.copy(contrast = v); Parameter.Saturation -> a.copy(saturation = v)
        Parameter.Vibrance -> a.copy(vibrance = v); Parameter.Warmth -> a.copy(warmth = v)
        Parameter.Tint -> a.copy(tint = v); Parameter.Sharpness -> a.copy(sharpness = v)
        Parameter.Clarity -> a.copy(clarity = v); Parameter.Glow -> a.copy(glow = v); Parameter.LoFi -> a.copy(loFi = v)
    }

    private fun applyAndFinish() {
        if (saving) return
        saving = true
        scope.launch {
            // The crop belongs to the newest preview, which may still be on its way.
            renderJob?.join()
            val base = current ?: return@launch finish()
            val cropRect = cropView.currentCropRect() ?: return@launch finish()
            val result = withContext(Dispatchers.IO) {
                val bmp = PhotoFilterRenderer.apply(base, adjustments)
                val left = cropRect.left.coerceIn(0f, (bmp.width - 1).toFloat()).toInt()
                val top = cropRect.top.coerceIn(0f, (bmp.height - 1).toFloat()).toInt()
                val right = cropRect.right.coerceIn((left + 1).toFloat(), bmp.width.toFloat()).toInt()
                val bottom = cropRect.bottom.coerceIn((top + 1).toFloat(), bmp.height.toFloat()).toInt()
                val cropped = Bitmap.createBitmap(bmp, left, top, right - left, bottom - top)
                val outFile = app.pinimage.util.PersistentImageStore.createFile(this@EditActivity, "edit")
                FileOutputStream(outFile).use { cropped.compress(Bitmap.CompressFormat.PNG, 100, it) }
                if (cropped != bmp) cropped.recycle()
                if (!bmp.isRecycled) bmp.recycle()
                Uri.fromFile(outFile).toString()
            }
            if (itemId != null) {
                app.pinimage.float.ViewRegistry.get(itemId!!)?.replaceImage(result)
            } else {
                // A screenshot has no pin yet, and nobody waits for the result.
                FloatController.pin(result)
            }
            val data = Intent().apply {
                putExtra(EXTRA_RESULT_URI, result)
                putExtra(EXTRA_ITEM_ID, itemId)
            }
            setResult(Activity.RESULT_OK, data)
            finish()
        }
    }

    override fun onDestroy() {
        (application as app.pinimage.PinImageApp).container.updater.workClosed()
        renderJob?.cancel()
        preview?.takeIf { it !== current && it !== source }?.recycle()
        current?.takeIf { it !== source }?.recycle()
        retiredBitmaps.distinct().filterNot { it.isRecycled }.forEach { it.recycle() }
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        const val EXTRA_URI = "extra_uri"
        const val EXTRA_ITEM_ID = "extra_item_id"
        const val EXTRA_RESULT_URI = "extra_result_uri"
    }
}
