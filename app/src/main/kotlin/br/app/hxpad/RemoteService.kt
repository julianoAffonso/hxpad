package br.app.hxpad

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import br.app.hxpad.bridge.Os
import br.app.hxpad.bridge.gui.ViewState
import br.app.hxpad.bridge.gui.statusOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Keeps the app alive, the device awake and its Wi-Fi quick while the remote control is on, with the screen off too: the unit ends a
 * session after some 4 s of silence, which is what a radio that sleeps makes. With no unit there it only waits, and holds nothing. It does
 * nothing by itself: it goes on for as long as [PhoneRemote] is on, and ends with it. Android starts it again if it ends the app for want of memory, and never when the device is
 * turned on.
 */
class RemoteService : Service() {
    private val scope = CoroutineScope(Dispatchers.Main)
    private var following: Job? = null
    private var awake: PowerManager.WakeLock? = null
    private var radio: WifiManager.WifiLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    @SuppressLint("InlinedApi")        // the kind is Android 10's; before it ServiceCompat leaves it out
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val remote = PhoneRemote.of(application)
        try { ServiceCompat.startForeground(this, ID, notification(line(remote.control.view.value)), ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE) }
        catch (e: Exception) { Log.w("hxpad", "Android did not let the remote control stay", e); remote.refuse(); end(); return START_NOT_STICKY }
        runs = true
        getSystemService(NotificationManager::class.java)?.cancel(STOPPED)
        if (intent?.action == STOP) remote.turn(false)
        if (following == null) {
            if (!remote.control.view.value.waiting) hold()
            following = scope.launch {
                // while it waits for the unit nobody is served, and the device may sleep: it is looked for again whenever the device is awake
                launch { remote.control.view.map { it.waiting }.distinctUntilChanged().collect { if (it) letGo() else if (remote.control.on.value) hold() } }
                combine(remote.control.on, remote.control.view) { on, view -> on to line(view) }.distinctUntilChanged().collect { (on, line) ->
                    if (!on) end() else getSystemService(NotificationManager::class.java)?.notify(ID, notification(line))
                }
            }
        }
        return START_STICKY
    }

    // no time limit: it is on for as long as the user leaves it on, and every way out of here lets them go
    @SuppressLint("WakelockTimeout")
    private fun hold() {
        if (awake != null) return
        awake = getSystemService(PowerManager::class.java)?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "hxpad:remote")?.also { it.setReferenceCounted(false); it.acquire() }
        // from Android 14 on the older kind is taken for the newer one
        @Suppress("DEPRECATION") val kind = if (Build.VERSION.SDK_INT >= 34) WifiManager.WIFI_MODE_FULL_LOW_LATENCY else WifiManager.WIFI_MODE_FULL_HIGH_PERF
        radio = runCatching { (applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager)?.createWifiLock(kind, "hxpad:remote")?.also { it.setReferenceCounted(false); it.acquire() } }.getOrNull()
    }

    private fun letGo() {
        awake?.let { runCatching { it.release() } }; awake = null
        radio?.let { runCatching { it.release() } }; radio = null
    }

    private fun end() { runs = false; letGo(); ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE); stopSelf() }

    override fun onDestroy() {
        scope.cancel()
        runs = false
        letGo()
        super.onDestroy()
    }

    /** How it goes, and where it is reached; never the code, which would be there for whoever holds the device locked. */
    private fun line(view: ViewState): String {
        val status = statusOf(view, phoneWords(this).status, Os.LINUX)
        return if (view.device == null && view.start == null && view.serving != null) "${status.line} · ${view.serving?.shown}" else status.line
    }

    private fun notification(line: String): Notification {
        getSystemService(NotificationManager::class.java)?.createNotificationChannel(NotificationChannel(CHANNEL, getString(R.string.remote_control), NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val stop = PendingIntent.getService(this, 0, Intent(this, RemoteService::class.java).setAction(STOP), PendingIntent.FLAG_IMMUTABLE)
        return NotificationCompat.Builder(this, CHANNEL).setSmallIcon(R.drawable.ic_work).setContentTitle(getString(R.string.remote_control)).setContentText(line)
            .setContentIntent(open).setOngoing(true).setOnlyAlertOnce(true).addAction(0, getString(R.string.remote_stop), stop).build()
    }

    companion object {
        /** It was not let go on: said where its notification was, which is gone with it. */
        internal fun tellStopped(context: Context) {
            val manager = context.getSystemService(NotificationManager::class.java) ?: return
            manager.createNotificationChannel(NotificationChannel(CHANNEL, context.getString(R.string.remote_control), NotificationManager.IMPORTANCE_LOW))
            val open = PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
            val said = context.getString(R.string.remote_refused)
            runCatching { manager.notify(STOPPED, NotificationCompat.Builder(context, CHANNEL).setSmallIcon(R.drawable.ic_work).setContentTitle(context.getString(R.string.remote_control)).setContentText(said)
                .setStyle(NotificationCompat.BigTextStyle().bigText(said)).setContentIntent(open).setAutoCancel(true).build()) }
        }

        private const val STOPPED = 3
        private const val CHANNEL = "remote"
        private const val ID = 2
        internal const val STOP = "br.app.hxpad.REMOTE_STOP"
        /** there is one, seen or not */
        @Volatile internal var runs = false
            private set
    }
}
