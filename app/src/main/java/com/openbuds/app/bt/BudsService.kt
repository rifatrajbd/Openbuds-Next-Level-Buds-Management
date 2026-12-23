package com.openbuds.app.bt

import android.app.*
import android.bluetooth.BluetoothDevice
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import com.openbuds.app.MainActivity
import com.openbuds.app.PopupActivity
import com.openbuds.app.R
import com.openbuds.app.app
import com.openbuds.app.core.Battery
import com.openbuds.app.core.BudsState
import com.openbuds.app.three.Shapes
import com.openbuds.app.ui.lookOf
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged

/** Keeps the connection alive in the background and shows battery in a notification. */
class BudsService : Service() {
    private val scope = MainScope()
    private var watching = false
    private var popupShown = false

    override fun onBind(intent: Intent?) = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val address = intent?.getStringExtra(EXTRA_ADDRESS)
        try {
            ServiceCompat.startForeground(
                this, NOTIFICATION_ID, notification("Connecting", null),
                if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE else 0
            )
        } catch (e: Exception) {
            // Permission was revoked, or the system won't allow a background start now.
            Log.w("OpenBuds", "Can't run in the foreground", e)
            stopSelf()
            return START_NOT_STICKY
        }
        app.music // Puts settings back even if the music app has gone.
        if (address != null) {
            app.buds.connect(address)
            prepare3D(address)
        }
        watch()
        return START_NOT_STICKY
    }

    /** Shapes take a moment to build, so have them ready before the popup needs them. */
    private fun prepare3D(address: String) {
        val name = app.buds.paired().firstOrNull { it.address == address }?.model?.name ?: return
        lookOf(name)?.let { scope.launch { Shapes.of(it.style) } }
    }

    private fun watch() {
        if (watching) return
        watching = true
        scope.launch {
            combine(app.buds.connection, app.buds.state) { connection, state ->
                Triple(connection, summary(state), state.hasBattery)
            }.distinctUntilChanged().collect { (connection, summary, hasBattery) ->
                when (connection) {
                    is Connection.Connecting -> show(connection.name, "Connecting")
                    is Connection.Ready -> {
                        show(connection.name, summary)
                        if (!popupShown && hasBattery) {
                            popupShown = true
                            openPopup()
                        }
                    }
                    else -> stopSelf()
                }
            }
        }
    }

    private fun openPopup() {
        val awake = getSystemService(PowerManager::class.java).isInteractive
        val locked = getSystemService(KeyguardManager::class.java).isKeyguardLocked
        if (!app.settings.popup || MainActivity.visible || !awake || locked || !Settings.canDrawOverlays(this)) return
        startActivity(Intent(this, PopupActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    private fun show(title: String, text: String) =
        getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, notification(title, text))

    private fun notification(title: String, text: String?): Notification {
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, "Connected buds", NotificationManager.IMPORTANCE_LOW)
        )
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_buds)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .build()
    }

    private fun summary(state: BudsState): String {
        fun part(label: String, battery: Battery?) = battery?.let { "$label ${it.level}%" }
        return listOfNotNull(part("Left", state.left), part("Right", state.right), part("Case", state.case))
            .joinToString("  ·  ")
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL = "connection"
        private const val NOTIFICATION_ID = 1
        private const val EXTRA_ADDRESS = "address"

        fun connect(context: Context, address: String) {
            val intent = Intent(context, BudsService::class.java).putExtra(EXTRA_ADDRESS, address)
            try {
                ContextCompat.startForegroundService(context, intent)
            } catch (e: IllegalStateException) {
                Log.w("OpenBuds", "Background start refused", e)
            }
        }
    }
}

/** Connects when supported buds connect to the phone, even if the app isn't open. */
class ConnectionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val device = IntentCompat.getParcelableExtra(intent, BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
            ?: return
        val buds = context.app.buds
        if (!buds.canUseBluetooth) return
        when (intent.action) {
            BluetoothDevice.ACTION_ACL_CONNECTED ->
                if (buds.modelOf(device) != null) BudsService.connect(context, device.address)
            BluetoothDevice.ACTION_ACL_DISCONNECTED -> buds.disconnected(device.address)
        }
    }
}
