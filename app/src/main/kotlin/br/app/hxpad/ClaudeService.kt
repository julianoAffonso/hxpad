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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Keeps the app alive while Claude is turned on, so that the unit and the connection to the relay outlive the screen going off.
 * With a unit there the device is kept awake and its Wi-Fi quick, for the unit ends a session after some 4 s of silence; with
 * none it only waits. Its notification says how it goes, and another one, which is heard, says that something waits for the
 * person. Android does not start it again after ending the app: with no screen there is no unit to answer for.
 */
class ClaudeService : Service() {
    private val scope = CoroutineScope(Dispatchers.Main)
    private var following: Job? = null
    private var awake: PowerManager.WakeLock? = null
    private var radio: WifiManager.WifiLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    @SuppressLint("InlinedApi")        // the kind is Android 10's; before it ServiceCompat leaves it out
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val claude = PhoneClaude.current
        try {
            ServiceCompat.startForeground(this, ID, notification(line(claude?.relay?.state?.value)), ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
        } catch (e: Exception) {
            Log.w("hxpad", "Android did not let Claude's connection stay", e)
            claude?.refuse(); end(); return START_NOT_STICKY
        }
        if (intent?.action == STOP) claude?.turn(false)
        if (claude == null || !claude.relay.state.value.on) { end(); return START_NOT_STICKY }
        runs = true
        following?.cancel()
        following = scope.launch {
            launch { claude.model.state.map { it.link == Link.Connected }.distinctUntilChanged().collect { if (it) hold() else letGo() } }
            combine(claude.relay.state, claude.assistant.state) { relay, assistant ->
                Triple(relay.on, line(relay), relay.paused?.let { getString(R.string.claude_paused, it) }
                    ?: getString(R.string.claude_waits).takeIf { relay.asks != null || assistant.asks != null })
            }.distinctUntilChanged().collect { (on, line, waits) ->
                if (!on) end() else {
                    manager()?.notify(ID, notification(line))
                    if (waits != null) tell(waits) else manager()?.cancel(WAITS)
                }
            }
        }
        return START_NOT_STICKY
    }

    private fun manager() = getSystemService(NotificationManager::class.java)

    // no time limit: it is on for as long as the user leaves it on, and every way out of here lets them go
    @SuppressLint("WakelockTimeout")
    private fun hold() {
        if (awake != null) return
        awake = getSystemService(PowerManager::class.java)?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "hxpad:claude")?.also { it.setReferenceCounted(false); it.acquire() }
        // from Android 14 on the older kind is taken for the newer one
        @Suppress("DEPRECATION") val kind = if (Build.VERSION.SDK_INT >= 34) WifiManager.WIFI_MODE_FULL_LOW_LATENCY else WifiManager.WIFI_MODE_FULL_HIGH_PERF
        radio = runCatching { (applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager)?.createWifiLock(kind, "hxpad:claude")?.also { it.setReferenceCounted(false); it.acquire() } }.getOrNull()
    }

    private fun letGo() {
        awake?.let { runCatching { it.release() } }; awake = null
        radio?.let { runCatching { it.release() } }; radio = null
    }

    private fun end() {
        runs = false; following?.cancel(); letGo()
        manager()?.cancel(WAITS)
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE); stopSelf()
    }

    override fun onDestroy() {
        scope.cancel()
        runs = false
        letGo()
        manager()?.cancel(WAITS)
        super.onDestroy()
    }

    private fun line(state: RelayState?) = getString(when {
        state == null -> R.string.claude_connecting
        state.spentUntil > System.currentTimeMillis() -> R.string.claude_day_over
        state.trouble == Trouble.NO_INTERNET -> R.string.claude_no_internet
        state.trouble == Trouble.REFUSED -> R.string.claude_busy
        state.trouble == Trouble.UNREACHABLE -> R.string.claude_unreachable
        !state.connected -> R.string.claude_connecting
        state.linked -> R.string.claude_paired
        else -> R.string.claude_ready
    })

    private fun open() = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)

    private fun notification(line: String): Notification {
        manager()?.createNotificationChannel(NotificationChannel(CHANNEL, getString(R.string.claude), NotificationManager.IMPORTANCE_LOW))
        val stop = PendingIntent.getService(this, 0, Intent(this, ClaudeService::class.java).setAction(STOP), PendingIntent.FLAG_IMMUTABLE)
        return NotificationCompat.Builder(this, CHANNEL).setSmallIcon(R.drawable.ic_work).setContentTitle(getString(R.string.claude)).setContentText(line)
            .setStyle(NotificationCompat.BigTextStyle().bigText(line)).setContentIntent(open()).setOngoing(true).setOnlyAlertOnce(true)
            .addAction(0, getString(R.string.claude_turn_off), stop).build()
    }

    /** Something on the app's screen waits for the person, who is likely in Claude, on this device or another. */
    private fun tell(said: String) {
        manager()?.createNotificationChannel(NotificationChannel(ASKS, getString(R.string.claude_waits_channel), NotificationManager.IMPORTANCE_HIGH))
        runCatching {
            manager()?.notify(WAITS, NotificationCompat.Builder(this, ASKS).setSmallIcon(R.drawable.ic_work).setContentTitle(getString(R.string.claude)).setContentText(said)
                .setStyle(NotificationCompat.BigTextStyle().bigText(said)).setContentIntent(open()).setOnlyAlertOnce(true).setAutoCancel(true).build())
        }
    }

    companion object {
        private const val CHANNEL = "claude"
        private const val ASKS = "claude_asks"
        private const val ID = 4
        internal const val WAITS = 5
        internal const val STOP = "br.app.hxpad.CLAUDE_STOP"
        /** there is one, seen or not */
        @Volatile internal var runs = false
            private set
    }
}
