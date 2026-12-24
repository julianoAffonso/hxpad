package br.app.hxpad

import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Work on the unit that must not be cut short: a firmware's install or its run from RAM, and the editor's own long work (a backup,
 * a restore, presets changing places, an IR on its way). While any of it runs the app is not replaced by its update, and Android is
 * asked, by [WorkService], to leave the app alive though its screen is gone.
 */
object UnitWork {
    private val count = MutableStateFlow(0)
    val running: StateFlow<Int> = count.asStateFlow()
    private val installs = MutableStateFlow(0)
    /** a firmware is on its way into the unit, or running from its RAM: nothing else in the app may open the unit's USB */
    val firmware: StateFlow<Int> = installs.asStateFlow()

    /** With a [context] Android is asked to keep the app alive; without that the work goes on all the same, as long as Android lets it. */
    fun begin(context: Context? = null, firmware: Boolean = false) {
        count.update { it + 1 }
        if (firmware) installs.update { it + 1 }
        if (context != null) runCatching { context.startService(Intent(context, WorkService::class.java)) }
    }

    fun end(firmware: Boolean = false) {
        if (firmware) installs.update { (it - 1).coerceAtLeast(0) }
        count.update { (it - 1).coerceAtLeast(0) }
    }
}

/**
 * Keeps the app alive, and the device awake, while [UnitWork] runs: an app whose screen is gone can be ended by Android at any
 * moment, and a firmware half written leaves the unit needing another install. It is started from the app's own screen, does
 * nothing by itself and ends with the work. Its notification needs no permission: from Android 13 on, without one, it shows only in the
 * list of active apps, and the service runs the same.
 */
class WorkService : Service() {
    private val scope = CoroutineScope(Dispatchers.Main)
    private var awake: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    @SuppressLint("InlinedApi")        // the kind is Android 10's; before it ServiceCompat leaves it out
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // refused (the app was already out of sight): the work goes on without it
        try { ServiceCompat.startForeground(this, 1, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE) }
        catch (e: Exception) { android.util.Log.w("hxpad", "the work on the unit goes on without its service", e); stopSelf(); return START_NOT_STICKY }
        if (awake == null) {
            awake = getSystemService(PowerManager::class.java)?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "hxpad:work")?.also { it.setReferenceCounted(false); it.acquire(LONGEST_MS) }
            scope.launch { UnitWork.running.first { it == 0 }; stopSelf() }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        scope.cancel()
        runCatching { awake?.release() }
        super.onDestroy()
    }

    private fun notification(): android.app.Notification {
        getSystemService(NotificationManager::class.java)?.createNotificationChannel(NotificationChannel(CHANNEL, getString(R.string.work_channel), NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        return NotificationCompat.Builder(this, CHANNEL).setSmallIcon(R.drawable.ic_work).setContentTitle(getString(R.string.work_title)).setContentText(getString(R.string.work_text))
            .setContentIntent(open).setOngoing(true).build()
    }

    private companion object {
        const val CHANNEL = "work"
        /** longer than any work here takes; a unit that never answers must not keep the device awake for a day */
        const val LONGEST_MS = 2 * 60 * 60 * 1000L
    }
}

/** The editor is reading or writing something long on the unit: the app's own update waits for its end. */
val UiState.working: Boolean get() = backup != null || reordering || importing.isNotEmpty()
