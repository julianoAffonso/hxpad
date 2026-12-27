package br.app.hxpad

import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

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
