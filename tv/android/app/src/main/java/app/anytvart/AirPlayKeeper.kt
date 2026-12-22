package app.anytvart

import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.Network
import android.os.Handler
import android.os.Looper

/**
 * Keeps the AirPlay receiver (io.github.jqssun.airplay) running. OnePlus's firmware blocks that app from
 * starting at boot, so after a power-off AirPlay was dead until somebody opened it by hand. This app does
 * start with the TV (it is the home screen), so it wakes the receiver.
 *
 * The nudge is the receiver's own "device booted" message. It starts the server in the background, opens
 * nothing on screen, and does nothing if the server is already running. Never probe port 7000 to check:
 * the receiver counts any connection as a phone and opens its screen.
 */
class AirPlayKeeper(private val ctx: Context) {
    private val main = Handler(Looper.getMainLooper())
    private var started = false

    private val screenOn = object : BroadcastReceiver() {
        override fun onReceive(c: Context?, i: Intent?) = soon()
    }
    private val network = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(n: Network) { main.post { soon() } }
    }
    private val beat = object : Runnable {
        override fun run() { wake(ctx); main.postDelayed(this, 3 * 60_000L) }
    }

    fun start() {
        if (started) return
        started = true
        ctx.registerReceiver(screenOn, IntentFilter(Intent.ACTION_SCREEN_ON))
        try { ctx.getSystemService(ConnectivityManager::class.java)?.registerDefaultNetworkCallback(network) } catch (e: Exception) { }
        main.post(beat)
        soon()
    }

    fun stop() {
        if (!started) return
        started = false
        main.removeCallbacksAndMessages(null)
        try { ctx.unregisterReceiver(screenOn) } catch (e: Exception) { }
        try { ctx.getSystemService(ConnectivityManager::class.java)?.unregisterNetworkCallback(network) } catch (e: Exception) { }
    }

    /** The TV is busy just after it turns on, so ask a few times. */
    private fun soon() { for (s in longArrayOf(2, 10, 30)) main.postDelayed({ wake(ctx) }, s * 1000) }

    companion object {
        private const val PKG = "io.github.jqssun.airplay"
        fun wake(ctx: Context) {
            try {
                ctx.sendBroadcast(Intent("android.intent.action.QUICKBOOT_POWERON")
                    .setComponent(ComponentName(PKG, "$PKG.BootReceiver"))
                    .addFlags(Intent.FLAG_INCLUDE_STOPPED_PACKAGES or Intent.FLAG_RECEIVER_FOREGROUND))
            } catch (e: Exception) { android.util.Log.w("AirPlayKeeper", "wake failed: $e") }
        }
    }
}
