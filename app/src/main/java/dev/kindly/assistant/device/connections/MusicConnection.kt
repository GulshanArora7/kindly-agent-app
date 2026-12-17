package dev.kindly.assistant.device.connections

import android.app.SearchManager
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.provider.MediaStore
import android.view.KeyEvent
import dev.kindly.assistant.core.Catalog

/** Music: asking the player for something by name, and the same buttons a headset has. */
internal object MusicConnection : PhoneConnection {
    override val info = Catalog.MUSIC

    override fun offeredBy(phone: Phone, pkg: String) =
        phone.isA(pkg, Intent.CATEGORY_APP_MUSIC) || phone.handles(pkg, Intent(MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH))

    override fun run(phone: Phone, action: String, args: Map<String, String>, app: String): String = when (action) {
        "play" -> play(phone, args["what"], app)
        "pause" -> key(phone, KeyEvent.KEYCODE_MEDIA_PAUSE, "paused")
        "resume" -> key(phone, KeyEvent.KEYCODE_MEDIA_PLAY, "playing")
        "next" -> key(phone, KeyEvent.KEYCODE_MEDIA_NEXT, "skipped to the next track")
        "previous" -> key(phone, KeyEvent.KEYCODE_MEDIA_PREVIOUS, "went back a track")
        else -> "failed: there is no such action"
    }

    private fun play(phone: Phone, what: String?, app: String): String {
        val wanted = what?.trim().orEmpty()
        if (wanted.isEmpty()) return "failed: say what to play"
        val intent = Intent(MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH)
            .putExtra(MediaStore.EXTRA_MEDIA_FOCUS, "vnd.android.cursor.item/*")
            .putExtra(SearchManager.QUERY, wanted)
        return phone.handTo(app, intent, "asked the player for \"$wanted\". It may start in the background; say what you asked it for and finish")
    }

    /** Presses a media key. It goes to whatever is playing. */
    private fun key(phone: Phone, code: Int, done: String): String {
        val audio = phone.context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
        audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
        return "ok, $done"
    }
}
