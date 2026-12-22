package app.anytvart

import android.app.Activity
import android.os.Bundle
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager

/** The same picture as a normal screen. Any key press leaves it. */
class ArtActivity : Activity() {
    private var view: ArtView? = null
    private var controller: ArtController? = null
    private var still: StillView? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val root = getExternalFilesDir(null) ?: filesDir
        if (StillView.available(root)) {
            val s = StillView(this, root)
            still = s
            setContentView(s)
            return
        }
        val v = ArtView(this, root)
        view = v
        controller = ArtController(this, v)
        setContentView(v)
    }

    override fun onResume() {
        super.onResume()
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
        controller?.start()
        still?.start()
    }

    override fun onPause() {
        controller?.stop()
        still?.stop()
        super.onPause()
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        still?.let { s -> return StillView.handleKey(event, s, { finish() }, { super.dispatchKeyEvent(it) }) }
        if (event.action == KeyEvent.ACTION_DOWN) { finish(); return true }
        return super.dispatchKeyEvent(event)
    }

    override fun onDestroy() {
        view?.release()
        still?.release()
        view = null
        still = null
        super.onDestroy()
    }
}
