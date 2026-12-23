package com.openbuds.app.bt

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.widget.Toast
import com.openbuds.app.MainActivity
import com.openbuds.app.app
import com.openbuds.app.core.BudsCommand
import com.openbuds.app.core.NoiseMode
import com.openbuds.app.ui.label
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.combine

/** Quick Settings tile that steps through ANC, transparency and off. */
class NoiseTile : TileService() {
    private var scope: CoroutineScope? = null

    override fun onStartListening() {
        scope?.cancel()
        scope = MainScope().also { scope ->
            scope.launch {
                combine(app.buds.connection, app.buds.state, ::Pair).collect { (connection, state) ->
                    val mode = state.noiseMode.takeIf { connection is Connection.Ready }
                    val tile = qsTile ?: return@collect
                    tile.state = when (mode) {
                        null, NoiseMode.OFF -> Tile.STATE_INACTIVE
                        else -> Tile.STATE_ACTIVE
                    }
                    if (Build.VERSION.SDK_INT >= 29) tile.subtitle = mode?.label ?: "Not connected"
                    tile.updateTile()
                }
            }
            scope.launch {
                app.buds.messages.collect { Toast.makeText(this@NoiseTile, it, Toast.LENGTH_SHORT).show() }
            }
        }
    }

    override fun onStopListening() {
        scope?.cancel()
        scope = null
    }

    override fun onClick() {
        val next = when (app.buds.state.value.noiseMode) {
            NoiseMode.OFF -> NoiseMode.ANC
            NoiseMode.ANC -> NoiseMode.TRANSPARENCY
            NoiseMode.TRANSPARENCY -> NoiseMode.OFF
            null -> return openApp()
        }
        app.buds.send(BudsCommand.SetNoise(next))
    }

    @SuppressLint("StartActivityAndCollapseDeprecated")
    @Suppress("DEPRECATION")
    private fun openApp() {
        val intent = Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (Build.VERSION.SDK_INT >= 34) {
            startActivityAndCollapse(PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_IMMUTABLE))
        } else {
            startActivityAndCollapse(intent)
        }
    }
}
