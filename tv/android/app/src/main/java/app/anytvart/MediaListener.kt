package app.anytvart

import android.content.ComponentName
import android.content.Intent
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.service.notification.NotificationListenerService

/**
 * Lets the art app see what is playing (Android requires an enabled notification listener for that).
 * It reads no notifications.
 *
 * It also does one job: when music starts arriving over AirPlay (audio only, not mirroring), the AirPlay
 * receiver pops up its own big white player. A second later this takes over with home and the art
 * screensaver, whose caption then shows the song. Mirroring is left alone.
 *
 * Enabled with: cmd notification allow_listener app.anytvart/app.anytvart.MediaListener
 */
class MediaListener : NotificationListenerService() {
    private val main = Handler(Looper.getMainLooper())
    private val receiverPkg = "io.github.jqssun.airplay"
    private var controller: MediaController? = null
    private var keeper: AirPlayKeeper? = null
    private var tookOver = false   // once per listening session, so pausing and resuming doesn't keep jumping

    private val sessionsChanged = MediaSessionManager.OnActiveSessionsChangedListener { list -> attach(list ?: emptyList()) }

    private val callback = object : MediaController.Callback() {
        override fun onPlaybackStateChanged(state: PlaybackState?) { onState(state) }
        override fun onSessionDestroyed() { tookOver = false; controller = null }
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        if (keeper == null) keeper = AirPlayKeeper(applicationContext).also { it.start() }
        val msm = getSystemService(MEDIA_SESSION_SERVICE) as? MediaSessionManager ?: return
        val me = ComponentName(this, MediaListener::class.java)
        try {
            msm.addOnActiveSessionsChangedListener(sessionsChanged, me, main)
            attach(msm.getActiveSessions(me))
        } catch (e: SecurityException) { }
    }

    override fun onDestroy() { keeper?.stop(); keeper = null; super.onDestroy() }

    override fun onListenerDisconnected() {
        (getSystemService(MEDIA_SESSION_SERVICE) as? MediaSessionManager)?.removeOnActiveSessionsChangedListener(sessionsChanged)
        controller?.unregisterCallback(callback); controller = null
        super.onListenerDisconnected()
    }

    private fun attach(list: List<MediaController>) {
        val c = list.firstOrNull { it.packageName == receiverPkg }
        if (c?.sessionToken == controller?.sessionToken) return
        controller?.unregisterCallback(callback)
        controller = c
        if (c == null) { tookOver = false; return }   // the receiver's session went away: next song may take over again
        c.registerCallback(callback, main)
        onState(c.playbackState)
    }

    private fun onState(state: PlaybackState?) {
        when (state?.state) {
            PlaybackState.STATE_PLAYING -> if (!tookOver) {
                tookOver = true
                main.postDelayed({
                    // still playing music (the session is only active for audio, not mirroring)
                    if (controller?.playbackState?.state == PlaybackState.STATE_PLAYING && !ArtDream.running) {
                        try {
                            startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                        } catch (e: Exception) { }
                        main.postDelayed({ ArtNow.start(this) }, 400)
                    }
                }, 1200)
            }
            PlaybackState.STATE_STOPPED, PlaybackState.STATE_NONE -> tookOver = false
        }
    }
}
