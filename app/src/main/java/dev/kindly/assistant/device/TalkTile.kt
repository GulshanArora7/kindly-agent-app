package dev.kindly.assistant.device

import android.content.Intent
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import dev.kindly.assistant.ui.MainActivity

/**
 * The "Talk to Kindly" tile in the phone's quick settings. It is how a request is started from
 * inside another app, now that nothing floats on the screen while Kindly is idle.
 */
class TalkTile : TileService() {
    override fun onStartListening() {
        qsTile?.apply {
            state = if (AssistantService.instance.value != null) Tile.STATE_INACTIVE else Tile.STATE_UNAVAILABLE
            updateTile()
        }
    }

    override fun onClick() {
        val service = AssistantService.instance.value
        if (service != null) {
            service.talkFromShade()
        } else {
            // Not switched on yet: open the app, where the setup card explains what to do.
            val open = Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            runCatching { @Suppress("DEPRECATION") startActivityAndCollapse(open) }
        }
    }
}
