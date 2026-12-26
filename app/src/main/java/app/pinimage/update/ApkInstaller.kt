package app.pinimage.update

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import android.util.Log
import androidx.core.content.IntentCompat
import app.pinimage.MainActivity
import app.pinimage.PinImageApp
import app.pinimage.float.FloatController
import java.io.File

/** Android replaces the app in one step: an update that is refused or interrupted leaves the old version as it was. */
internal object ApkInstaller {
    /** [ask] has Android show its own question first, so that nothing being worked on is closed without a word. */
    fun install(context: Context, apk: File, ask: Boolean, onSession: (Int) -> Unit) {
        val installer = context.packageManager.packageInstaller
        // One that was left unanswered would only take up space.
        installer.mySessions.forEach { runCatching { installer.abandonSession(it.sessionId) } }
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(context.packageName)
            setSize(apk.length())
            // From the second update on Android need not ask again.
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) setRequireUserAction(
                if (ask) PackageInstaller.SessionParams.USER_ACTION_REQUIRED else PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED,
            )
        }
        val id = installer.createSession(params)
        onSession(id)
        try {
            installer.openSession(id).use { session ->
                session.openWrite("app.apk", 0, apk.length()).use { output ->
                    apk.inputStream().use { it.copyTo(output) }
                    session.fsync(output)
                }
                val answer = Intent(context, InstallReceiver::class.java)
                val mutable = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
                session.commit(PendingIntent.getBroadcast(context, id, answer, PendingIntent.FLAG_UPDATE_CURRENT or mutable).intentSender)
            }
        } catch (error: Exception) {
            runCatching { installer.abandonSession(id) }
            throw error
        }
    }
}

/** Android's progress on an install this app asked for. */
class InstallReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val session = intent.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, -1)
        val updater = (context.applicationContext as PinImageApp).container.updater
        when (val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                val confirm = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_INTENT, Intent::class.java)
                if (confirm == null) updater.onInstallEnded(session, cancelled = false)
                else context.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
            PackageInstaller.STATUS_SUCCESS -> Unit
            else -> {
                Log.w("PinImage", "Install ended with $status: ${intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)}")
                updater.onInstallEnded(session, cancelled = status == PackageInstaller.STATUS_FAILURE_ABORTED)
            }
        }
    }
}

/** Runs in the new version, right after it took the old one's place. */
class ReplacedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        val (reopen, pins) = (context.applicationContext as PinImageApp).container.updater.takeScreen()
        if (pins) FloatController.showAll()
        if (reopen) runCatching { context.startActivity(Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }
}
