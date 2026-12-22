package app.anytvart

import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle

/** Starts the art screensaver right now (the system's own "start dreaming"), or the full-screen art if that is refused. */
object ArtNow {
    fun start(ctx: Context) {
        try {
            ctx.startActivity(Intent(Intent.ACTION_MAIN)
                .setComponent(ComponentName("com.android.systemui", "com.android.systemui.Somnambulator"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: Exception) {
            ctx.startActivity(Intent(ctx, ArtActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }
}

/**
 * The OnePlus button. A short press asks for the OnePlus launcher (which the debloat switched off); this
 * answers that request instead and opens the art. A long press (power menu) is the TV's own and untouched.
 */
class ArtButtonActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ArtNow.start(this)
        finish()
        overridePendingTransition(0, 0)
    }
}
