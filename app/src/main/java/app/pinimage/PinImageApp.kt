package app.pinimage

import android.app.Application
import app.pinimage.data.AppContainer
import app.pinimage.float.FloatController
import app.pinimage.util.PersistentImageStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class PinImageApp : Application() {
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        FloatController.init(this)
        migrateLegacyImageUris()
    }

    private fun migrateLegacyImageUris() {
        appScope.launch {
            val boards = container.boards.boards
            val used = container.recent.items.value + boards.value.flatMap { board -> board.objects.map { it.imageUri } }
            val moved = used.distinct()
                .associateWith { PersistentImageStore.ensurePersistent(this@PinImageApp, it, arranged = true) }
                .filter { (old, new) -> old != new }
            if (moved.isEmpty()) return@launch
            // Read again: files may have been added while the old ones were copied.
            container.recent.replaceAll(container.recent.items.value.map { moved[it] ?: it })
            container.boards.replaceAll(boards.value.map { board ->
                board.copy(objects = board.objects.map { it.copy(imageUri = moved[it.imageUri] ?: it.imageUri) })
            })
        }
    }
}
