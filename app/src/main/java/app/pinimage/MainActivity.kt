package app.pinimage

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.core.content.IntentCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewModelScope
import app.pinimage.a11y.ScreenshotAccessibilityService
import app.pinimage.board.BoardActivity
import app.pinimage.data.AppContainer
import app.pinimage.data.AppSettings
import app.pinimage.data.move
import app.pinimage.float.FloatController
import app.pinimage.float.ViewRegistry
import app.pinimage.ui.BoardListScreen
import app.pinimage.ui.HomeActions
import app.pinimage.ui.HomeScreen
import app.pinimage.ui.SettingsActions
import app.pinimage.ui.SettingsScreen
import app.pinimage.ui.theme.PinImageTheme
import app.pinimage.update.UpdateState
import app.pinimage.util.PermissionChecks
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class MainViewModel(application: android.app.Application) : AndroidViewModel(application) {
    val container: AppContainer = (application as PinImageApp).container
    val settings = container.settings.snapshot.stateIn(viewModelScope, SharingStarted.Eagerly, AppSettings.Snapshot())
    val boards = container.boards.boards.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val recent = container.recent.items.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val pinned = container.floatingItems.items
    val groups = container.groups.groups

    /** One file goes straight onto the screen. Several stay in the library, where they can be pinned together. */
    fun addFiles(uris: List<Uri>, group: String?) {
        if (uris.isEmpty()) return
        container.updater.workOpened()
        container.scope.launch {
            // The newest file comes first in the library, so the last one is added first.
            val added = uris.asReversed().map { container.library.add(it.toString(), group) }
            container.updater.workClosed()
            val failed = added.count { it == null }
            if (failed > 0) {
                val context = getApplication<android.app.Application>()
                Toast.makeText(context, context.resources.getQuantityString(R.plurals.files_not_opened, failed, failed), Toast.LENGTH_LONG).show()
            }
            val single = added.singleOrNull()?.first ?: return@launch
            if (PermissionChecks.canDrawOverlays(getApplication())) FloatController.pin(single)
            else Toast.makeText(getApplication(), R.string.overlay_needed, Toast.LENGTH_LONG).show()
        }
    }

    fun launch(block: suspend () -> Unit) = viewModelScope.launch { block() }
}

class MainActivity : ComponentActivity() {

    private val vm: MainViewModel by viewModels()
    private var pendingReplaceItemId by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        FloatController.init(applicationContext)
        // A screen that is only being rebuilt, after turning the tablet for example, has handled its intent already.
        if (savedInstanceState != null) {
            pendingReplaceItemId = savedInstanceState.getString(EXTRA_TARGET_ITEM_ID)
        } else {
            if (intent?.action == ACTION_PICK_REPLACE) {
                pendingReplaceItemId = intent.getStringExtra(EXTRA_TARGET_ITEM_ID)
            }
            handleShareIntent(intent)
        }
        lifecycleScope.launch {
            if (vm.container.settings.snapshot.first().autoUpdate) vm.container.updater.checkQuietly()
        }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.RESUMED) {
                vm.container.updater.state.collectLatest { state ->
                    if (state is UpdateState.Installing) {
                        delay(INSTALL_WAIT_MS)
                        vm.container.updater.stopWaiting(state)
                    }
                }
            }
        }
        setContent {
            PinImageTheme {
                Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background, contentColor = MaterialTheme.colorScheme.onBackground) {
                    MainScaffold(
                        vm = vm,
                        pendingReplaceItemId = pendingReplaceItemId,
                        onReplaceConsumed = { pendingReplaceItemId = null },
                    )
                }
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(EXTRA_TARGET_ITEM_ID, pendingReplaceItemId)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.action == ACTION_PICK_REPLACE) {
            pendingReplaceItemId = intent.getStringExtra(EXTRA_TARGET_ITEM_ID)
        }
        handleShareIntent(intent)
    }

    private fun handleShareIntent(intent: Intent?) {
        val uris = when (intent?.action) {
            Intent.ACTION_SEND -> listOfNotNull(IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java))
            Intent.ACTION_SEND_MULTIPLE -> IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java).orEmpty()
            else -> return
        }
        // Never a path: another app must not reach into this one's own files.
        vm.addFiles(uris.filter { it.scheme == "content" }, group = null)
    }
}

const val ACTION_PICK_REPLACE = "app.pinimage.action.PICK_REPLACE"
const val EXTRA_TARGET_ITEM_ID = "extra_target_item_id"
private const val INSTALL_WAIT_MS = 20_000L

private enum class Tab(@StringRes val label: Int, @DrawableRes val icon: Int) {
    Library(R.string.tab_home, R.drawable.ic_library),
    Boards(R.string.tab_board, R.drawable.ic_board),
    Settings(R.string.tab_settings, R.drawable.ic_settings),
}

private class Access(val overlay: Boolean, val screenshots: Boolean, val notifications: Boolean)

private fun accessOf(context: Context) = Access(
    overlay = PermissionChecks.canDrawOverlays(context),
    screenshots = PermissionChecks.isAccessibilityEnabled(context, ScreenshotAccessibilityService::class.java),
    notifications = PermissionChecks.canPostNotifications(context),
)

@Composable
private fun MainScaffold(vm: MainViewModel, pendingReplaceItemId: String?, onReplaceConsumed: () -> Unit) {
    val context = LocalContext.current
    val settings by vm.settings.collectAsStateWithLifecycle()
    val boards by vm.boards.collectAsStateWithLifecycle()
    val recent by vm.recent.collectAsStateWithLifecycle()
    val pinned by vm.pinned.collectAsStateWithLifecycle()
    val pins by FloatController.pins.collectAsStateWithLifecycle()
    val update by vm.container.updater.state.collectAsStateWithLifecycle()
    val groups by vm.groups.collectAsStateWithLifecycle()
    val backup by vm.container.backup.state.collectAsStateWithLifecycle()
    var tab by rememberSaveable { mutableStateOf(Tab.Library) }
    var groupId by rememberSaveable { mutableStateOf<String?>(null) }
    val group = groups.firstOrNull { it.id == groupId }

    // Permissions are given in Android's own settings, so they are read again on every return.
    var access by remember { mutableStateOf(accessOf(context)) }
    LifecycleResumeEffect(Unit) {
        access = accessOf(context)
        onPauseOrDispose {}
    }
    val captureOn = settings.floatingButton && access.screenshots

    fun openSettings(action: String, own: Boolean) {
        val target = Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(if (own) target.setData(Uri.parse("package:${context.packageName}")) else target)
    }

    fun setCapture(on: Boolean) {
        vm.launch { vm.container.settings.setFloatingButton(on) }
        if (on && !access.screenshots) openSettings(Settings.ACTION_ACCESSIBILITY_SETTINGS, own = false)
    }

    val pickReplacement = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        val target = pendingReplaceItemId
        if (uri != null && target != null) {
            vm.launch {
                val (stable, _) = vm.container.library.add(uri.toString()) ?: return@launch
                ViewRegistry.get(target)?.replaceImage(stable)
            }
        }
        onReplaceConsumed()
    }
    val pickImages = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia()) { vm.addFiles(it, groupId) }
    val pickFiles = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { vm.addFiles(it, groupId) }
    val saveBackup = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri != null) vm.container.backup.save(uri)
    }
    val restoreBackup = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.container.backup.restore(uri)
    }
    val askNotifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        access = accessOf(context)
        // Android asks only twice; after that its settings page is the only way.
        if (!granted) openNotificationSettings(context)
    }
    val onlyImages = PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)

    // Remembered over a rebuild, so that turning the tablet does not open a second picker over the first.
    var pickingFor by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(pendingReplaceItemId) {
        if (pendingReplaceItemId != null && pendingReplaceItemId != pickingFor) pickReplacement.launch(onlyImages)
        pickingFor = pendingReplaceItemId
    }

    fun edit(block: suspend (AppSettings) -> Unit) {
        vm.launch { block(vm.container.settings) }
    }

    Navigation(tab, { tab = it }) {
        when (tab) {
            Tab.Library -> HomeScreen(
                library = recent,
                groups = groups,
                group = group,
                pins = pins,
                hasPins = pinned.isNotEmpty(),
                metadata = vm.container.libraryMetadata,
                canOverlay = access.overlay,
                captureOn = captureOn,
                update = update,
                actions = HomeActions(
                    allowOverlay = { openSettings(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, own = true) },
                    toggleCapture = { setCapture(!captureOn) },
                    setPinsShown = { if (it) FloatController.showAll() else FloatController.hideAll() },
                    addImage = { pickImages.launch(onlyImages) },
                    addFile = { pickFiles.launch(arrayOf("application/pdf", "application/epub+zip")) },
                    toggle = { if (access.overlay) FloatController.toggle(it) else openSettings(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, own = true) },
                    remove = { uris -> vm.container.scope.launch { vm.container.library.remove(uris) } },
                    pin = { if (access.overlay) FloatController.pinAll(it) else openSettings(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, own = true) },
                    showGroup = { groupId = it },
                    createGroup = vm.container.groups::create,
                    renameGroup = vm.container.groups::rename,
                    deleteGroup = vm.container.groups::delete,
                    moveTo = { uris, target -> vm.container.groups.update { it.move(uris, target) } },
                    update = vm.container.updater::install,
                    retryUpdate = vm.container.updater::retry,
                ),
            )
            Tab.Boards -> BoardListScreen(
                boards = boards,
                onCreate = { context.startActivity(Intent(context, BoardActivity::class.java)) },
                onOpen = { context.startActivity(Intent(context, BoardActivity::class.java).putExtra(BoardActivity.EXTRA_BOARD_ID, it.id)) },
                onDelete = { vm.container.boards.delete(it.id) },
            )
            Tab.Settings -> SettingsScreen(
                settings = settings,
                captureOn = captureOn,
                notificationsOn = access.notifications,
                update = update,
                backup = backup,
                actions = SettingsActions(
                    setInstantPin = { edit { s -> s.setInstantPin(it) } },
                    setCapture = ::setCapture,
                    setAutoSave = { edit { s -> s.setAutoSaveScreenshot(it) } },
                    setRememberPosition = { edit { s -> s.setRememberPosition(it) } },
                    setRememberSize = { edit { s -> s.setRememberSize(it) } },
                    setSnapToEdge = { edit { s -> s.setSnapToEdge(it) } },
                    setDefaultOpacity = { edit { s -> s.setDefaultOpacity(it) } },
                    setNotifications = {
                        if (!access.notifications && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            askNotifications.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                        } else openNotificationSettings(context)
                    },
                    setAutoUpdate = { edit { s -> s.setAutoUpdate(it) } },
                    checkUpdate = { vm.container.updater.check() },
                    installUpdate = vm.container.updater::install,
                    retryUpdate = vm.container.updater::retry,
                    saveBackup = { saveBackup.launch("Pin Image ${java.time.LocalDate.now()}.zip") },
                    restoreBackup = { restoreBackup.launch(arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream")) },
                ),
            )
        }
    }
}

private fun openNotificationSettings(context: Context) {
    context.startActivity(
        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
            .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
    )
}

/** Beside the content on a tablet, under it on a phone or in a narrow window. */
@Composable
private fun Navigation(current: Tab, onSelect: (Tab) -> Unit, content: @Composable () -> Unit) {
    BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding()) {
        if (maxWidth >= 720.dp) {
            Row(Modifier.fillMaxSize()) {
                Column(Modifier.padding(start = 12.dp, top = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Tab.entries.forEach { TabButton(it, it == current, Modifier.width(76.dp).height(60.dp)) { onSelect(it) } }
                }
                Box(Modifier.weight(1f)) { content() }
            }
        } else {
            Column(Modifier.fillMaxSize()) {
                Box(Modifier.weight(1f)) { content() }
                Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Tab.entries.forEach { TabButton(it, it == current, Modifier.weight(1f).height(52.dp)) { onSelect(it) } }
                }
            }
        }
    }
}

@Composable
private fun TabButton(tab: Tab, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val color = if (selected) MaterialTheme.colorScheme.onBackground else MaterialTheme.colorScheme.onSurfaceVariant
    Column(
        modifier = modifier
            .clip(MaterialTheme.shapes.small)
            .background(if (selected) MaterialTheme.colorScheme.outlineVariant else Color.Transparent)
            .selectable(selected, role = Role.Tab, onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically),
    ) {
        Icon(painterResource(tab.icon), contentDescription = null, tint = color)
        Text(stringResource(tab.label), style = MaterialTheme.typography.labelSmall, color = color)
    }
}
