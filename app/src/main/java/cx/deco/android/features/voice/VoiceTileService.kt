package cx.deco.android.features.voice

import android.annotation.SuppressLint
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import cx.deco.android.MainActivity

/**
 * voice.entry: "Modo voz" in Quick Settings. A tap opens the voice screen (the app comes to the front: the
 * microphone can only start there), which starts the session or shows the one going. Active during a session.
 */
class VoiceTileService : TileService() {
    override fun onStartListening() {
        super.onStartListening()
        qsTile?.run {
            state = if (VoiceHub.current?.model?.value != null) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
            updateTile()
        }
    }

    @SuppressLint("StartActivityAndCollapseDeprecated")
    override fun onClick() {
        super.onClick()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startActivityAndCollapse(VoiceService.openVoice(this))
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(
                Intent(this, MainActivity::class.java).setAction(VoiceService.ACTION_OPEN).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
    }
}
