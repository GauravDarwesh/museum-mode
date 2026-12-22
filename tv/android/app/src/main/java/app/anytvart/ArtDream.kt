package app.anytvart

import android.service.dreams.DreamService
import android.view.KeyEvent
import android.view.WindowManager

/**
 * The screensaver. With 4K clips in files/videos it shows those (StillView) and is interactive:
 * Back and Home close it, Left and Right change the painting, other buttons do nothing. Without
 * them it falls back to the original picture, which any key ends.
 */
class ArtDream : DreamService() {
    companion object { @Volatile var running = false }

    private var view: ArtView? = null
    private var still: StillView? = null
    private var controller: ArtController? = null

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        val root = getExternalFilesDir(null) ?: filesDir
        isFullscreen = true
        isScreenBright = true
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        if (StillView.available(root)) {
            isInteractive = true
            val s = StillView(this, root)
            still = s
            setContentView(s)
        } else {
            isInteractive = false
            val v = ArtView(this, root)
            view = v
            controller = ArtController(this, v)
            setContentView(v)
        }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val s = still ?: return super.dispatchKeyEvent(event)
        return StillView.handleKey(event, s, { finish() }, { super.dispatchKeyEvent(it) })
    }

    override fun onDreamingStarted() {
        super.onDreamingStarted()
        running = true
        still?.start()
        controller?.start()
    }

    override fun onDreamingStopped() {
        running = false
        still?.stop()
        controller?.stop()
        super.onDreamingStopped()
    }

    override fun onDetachedFromWindow() {
        controller?.stop()
        view?.release()
        still?.release()
        view = null
        still = null
        super.onDetachedFromWindow()
    }
}
