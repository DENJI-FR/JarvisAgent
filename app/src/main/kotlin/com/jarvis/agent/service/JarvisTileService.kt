package com.jarvis.agent.service

import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.provider.Settings
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.jarvis.agent.MainActivity

/**
 * Native Quick Settings Tile that lets users swipe down and tap Jarvis to immediately
 * launch the floating Now Bar pill and start listening over any app.
 */
class JarvisTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        syncTileState()
    }

    override fun onClick() {
        super.onClick()
        if (JarvisNowBarService.isRunning.value) {
            JarvisNowBarService.triggerListen(this)
            syncTileState(Tile.STATE_ACTIVE)
            return
        }

        if (Settings.canDrawOverlays(this)) {
            JarvisNowBarService.start(this, autoListen = true)
            syncTileState(Tile.STATE_ACTIVE)
        } else {
            val intent = Intent(this, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                putExtra(MainActivity.EXTRA_AUTO_LISTEN, true)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                val pendingIntent = PendingIntent.getActivity(
                    this,
                    REQUEST_CODE_OPEN,
                    intent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                startActivityAndCollapse(pendingIntent)
            } else {
                @Suppress("DEPRECATION")
                startActivityAndCollapse(intent)
            }
            syncTileState(Tile.STATE_INACTIVE)
        }
    }

    private fun syncTileState(overrideState: Int? = null) {
        val tile = qsTile ?: return
        tile.state = overrideState ?: if (JarvisNowBarService.isRunning.value) {
            Tile.STATE_ACTIVE
        } else {
            Tile.STATE_INACTIVE
        }
        tile.label = "Jarvis"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            tile.subtitle = if (tile.state == Tile.STATE_ACTIVE) "Listening Ready" else "Tap to Ask"
        }
        tile.updateTile()
    }

    companion object {
        private const val REQUEST_CODE_OPEN = 3091
    }
}
