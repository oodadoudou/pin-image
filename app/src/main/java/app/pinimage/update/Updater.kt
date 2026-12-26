package app.pinimage.update

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.util.Log
import app.pinimage.BuildConfig
import app.pinimage.float.FloatController
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

sealed interface UpdateState {
    data object Idle : UpdateState
    data object Checking : UpdateState
    data object Current : UpdateState
    data class Available(val release: Release) : UpdateState
    data class Downloading(val release: Release, val progress: Float) : UpdateState
    data class Installing(val release: Release) : UpdateState

    /** [release] is null when the check itself failed. The installed version is untouched either way. */
    data class Failed(val problem: UpdateProblem, val release: Release?) : UpdateState
}

/** Looks for a newer release on GitHub and hands a checked APK to Android's installer. */
class Updater(private val context: Context) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val downloader = Downloader(BuildConfig.UPDATE_FEED, allowPlainHttp = BuildConfig.DEBUG)
    private val preferences = context.getSharedPreferences("update", Context.MODE_PRIVATE)
    private val folder = File(context.cacheDir, "update")
    private val _state = MutableStateFlow<UpdateState>(UpdateState.Idle)
    val state: StateFlow<UpdateState> = _state.asStateFlow()

    /** Boards and pictures that are open right now. */
    private var openWork = 0
    @Volatile private var session: Int? = null

    fun workOpened() { openWork++ }

    fun workClosed() { openWork-- }

    private val busy: Boolean
        get() = when (_state.value) {
            is UpdateState.Checking, is UpdateState.Downloading, is UpdateState.Installing -> true
            else -> false
        }

    /** When the app is opened: at most twice a day, and silent unless there is something new. */
    fun checkQuietly() {
        val since = System.currentTimeMillis() - preferences.getLong(CHECKED_AT, 0)
        if (since in 0 until CHECK_EVERY_MS || _state.value !is UpdateState.Idle) return
        check(quiet = true)
    }

    fun check(quiet: Boolean = false) {
        if (busy) return
        if (!quiet) _state.value = UpdateState.Checking
        scope.launch {
            val result = runCatchingUpdate(null) {
                val release = withContext(Dispatchers.IO) { downloader.newer(BuildConfig.VERSION_NAME) }
                // A release that was found is looked for again next time, so its button does not wait half a day.
                if (release == null) preferences.edit().putLong(CHECKED_AT, System.currentTimeMillis()).apply()
                release?.let(UpdateState::Available) ?: UpdateState.Current
            }
            if (result != null && (!quiet || result is UpdateState.Available)) _state.value = result
        }
    }

    fun install(release: Release) {
        if (busy) return
        _state.value = UpdateState.Downloading(release, 0f)
        scope.launch {
            val problem = runCatchingUpdate(release) {
                withContext(Dispatchers.IO) {
                    val apk = downloader.download(release, folder) { _state.value = UpdateState.Downloading(release, it) }
                    requireOwn(apk, release)
                    rememberScreen()
                    // Set before Android is asked: its answer may come back first and must have the last word.
                    _state.value = UpdateState.Installing(release)
                    ApkInstaller.install(context, apk, ask = openWork > 0) { session = it }
                    folder.deleteRecursively()
                }
                null
            }
            if (problem != null) _state.value = problem
        }
    }

    /** Android's answer. After a success this process is replaced, so only the other outcomes matter here. */
    internal fun onInstallEnded(ended: Int, cancelled: Boolean) {
        // An older attempt that was put aside for the current one.
        if (session != null && session != ended) return
        val release = (_state.value as? UpdateState.Installing)?.release
        preferences.edit().remove(REOPEN).remove(PINS).apply()
        _state.value = when {
            release == null -> UpdateState.Idle
            cancelled -> UpdateState.Available(release)
            else -> UpdateState.Failed(UpdateProblem.NotInstalled, release)
        }
    }

    fun retry() {
        val failed = _state.value as? UpdateState.Failed ?: return
        // A file that did not match may have been replaced on the release page, so that page is read again.
        failed.release?.takeIf { failed.problem != UpdateProblem.Damaged }?.let(::install) ?: check()
    }

    /** Android's question was left without an answer: offers the update again. An install that goes on is not disturbed. */
    fun stopWaiting(installing: UpdateState.Installing) {
        _state.compareAndSet(installing, UpdateState.Available(installing.release))
    }

    private suspend fun runCatchingUpdate(release: Release?, block: suspend () -> UpdateState?): UpdateState? = try {
        block()
    } catch (error: CancellationException) {
        throw error
    } catch (error: Exception) {
        Log.w("PinImage", "Update failed", error)
        folder.deleteRecursively()
        UpdateState.Failed((error as? UpdateException)?.problem ?: UpdateProblem.NotInstalled, release)
    }

    /** The APK must be this app, the announced version, newer, and signed with the same key. */
    private fun requireOwn(apk: File, release: Release) {
        val packages = context.packageManager
        val new = packages.getPackageArchiveInfo(apk.path, PackageManager.GET_SIGNING_CERTIFICATES)
            ?: throw UpdateException(UpdateProblem.Damaged)
        val own = packages.getPackageInfo(context.packageName, PackageManager.GET_SIGNING_CERTIFICATES)
        val same = new.packageName == own.packageName && new.versionName == release.version &&
            new.longVersionCode > own.longVersionCode && new.signers().let { it.isNotEmpty() && it == own.signers() }
        if (!same) throw UpdateException(UpdateProblem.WrongApp)
    }

    private fun PackageInfo.signers(): Set<String> =
        signingInfo?.apkContentsSigners.orEmpty().map { it.toCharsString() }.toSet()

    private fun rememberScreen() {
        preferences.edit().putBoolean(REOPEN, true).putBoolean(PINS, FloatController.pins.value.shown.isNotEmpty()).commit()
    }

    /** What to bring back in the new version: the app itself, and the pins if any were on the screen. */
    internal fun takeScreen(): Pair<Boolean, Boolean> {
        val screen = preferences.getBoolean(REOPEN, false) to preferences.getBoolean(PINS, false)
        preferences.edit().remove(REOPEN).remove(PINS).apply()
        return screen
    }

    private companion object {
        const val CHECKED_AT = "checked_at"
        const val REOPEN = "reopen"
        const val PINS = "pins"
        const val CHECK_EVERY_MS = 12 * 60 * 60 * 1000L
    }
}
