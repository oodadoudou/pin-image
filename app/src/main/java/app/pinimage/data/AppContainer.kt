package app.pinimage.data

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

class AppContainer(context: Context) {
    val applicationContext: Context = context.applicationContext

    /** Work that goes on when its screen is closed. */
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    val settings = AppSettings(applicationContext)
    val floatingItems = FloatingItemRepository(applicationContext)
    val recent = RecentRepository(applicationContext)
    val libraryMetadata = LibraryMetadataStore(applicationContext)
    val boards = BoardRepository(applicationContext)
    val groups = GroupRepository(applicationContext)
    val library = Library(applicationContext, recent, libraryMetadata, groups, boards, floatingItems)
    val updater = app.pinimage.update.Updater(applicationContext)
    val backup = BackupManager(applicationContext, this)
}
