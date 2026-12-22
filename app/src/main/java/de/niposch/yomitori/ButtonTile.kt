package de.niposch.yomitori

import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService

/** Yomitori's button ([FloatingButton]) on and off from the quick settings; with the accessibility service off, it leads to turning that on */
class ButtonTile : TileService() {
    override fun onStartListening() = show()

    override fun onClick() {
        if (YomitoriAccessibilityService.isEnabled(this)) {
            FloatingButton.setShown(this, !FloatingButton.isShown(this))
            show()
            return
        }
        FloatingButton.setShown(this, true)
        val setup = FirstRunActivity.intent(this, FirstRunActivity.STEP_SERVICE).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startActivityAndCollapse(PendingIntent.getActivity(this, 0, setup, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(setup)
        }
    }

    private fun show() {
        val tile = qsTile ?: return
        tile.state = if (FloatingButton.isShown(this) && YomitoriAccessibilityService.isEnabled(this)) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.updateTile()
    }
}
