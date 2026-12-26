package app.pinimage.float

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class Pins(val shown: Set<String> = emptySet(), val hidden: Set<String> = emptySet())

/**
 * Thin static facade so non-service code (UI, accessibility service) can ask
 * the floating layer to do things without holding a service reference.
 */
object FloatController {

    private var appContext: Context? = null
    private val _pins = MutableStateFlow(Pins())

    /** What is on the screen right now, for the library and the screenshot button's menu. */
    val pins: StateFlow<Pins> = _pins.asStateFlow()

    private val _covered = MutableStateFlow(false)

    /** True while the photo editor is open: pins would lie over the picture being edited. */
    internal val covered: StateFlow<Boolean> = _covered.asStateFlow()

    internal fun coverPins(covered: Boolean) {
        _covered.value = covered
    }

    internal fun publish(pins: Pins) {
        _pins.value = pins
    }

    fun init(context: Context) {
        if (appContext == null) appContext = context.applicationContext
    }

    fun pin(uri: String) {
        val ctx = appContext ?: return
        FloatService.pinUri(ctx, uri)
    }

    fun pinAll(uris: List<String>) {
        appContext?.let { FloatService.pinAll(it, uris) }
    }

    fun toggle(uri: String) {
        appContext?.let { FloatService.toggleUri(it, uri) }
    }

    fun closeAll() {
        appContext?.let { FloatService.send(it, FloatService.ACTION_CLOSE_ALL) }
    }

    fun hideAll() {
        appContext?.let { FloatService.send(it, FloatService.ACTION_HIDE_ALL) }
    }

    fun showAll() {
        appContext?.let { FloatService.send(it, FloatService.ACTION_SHOW_ALL) }
    }
}
