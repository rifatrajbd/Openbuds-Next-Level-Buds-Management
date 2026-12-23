package com.openbuds.app.bt

import android.annotation.SuppressLint
import android.bluetooth.*
import android.companion.AssociationRequest
import android.companion.BluetoothDeviceFilter
import android.companion.CompanionDeviceManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.IntentSender
import android.os.Build
import android.os.SystemClock
import android.util.Log
import androidx.annotation.RequiresApi
import androidx.core.content.ContextCompat
import com.openbuds.app.Settings
import com.openbuds.app.core.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

sealed interface CodecAccess {
    /** Buds aren't connected for music, or this phone doesn't answer. */
    data object Unavailable : CodecAccess
    /** Before Android 13, only the system can do this. */
    data object TooOld : CodecAccess
    /** Android wants the user to link the buds to this app first. */
    data object NeedsApproval : CodecAccess
    data class Ready(val state: CodecState) : CodecAccess
}

/**
 * Reads and picks the Bluetooth codec. The calls aren't in the public SDK, but Android accepts them
 * from an app that the user has made the buds' companion.
 */
@SuppressLint("MissingPermission", "DiscouragedPrivateApi", "PrivateApi", "BlockedPrivateApi")
class CodecControl(private val context: Context, private val buds: BudsRepository, private val settings: Settings) {
    // These calls wait for Android's Bluetooth, which can take seconds in the middle of a codec change.
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))
    private val adapter get() = context.getSystemService(BluetoothManager::class.java)?.adapter
    @Volatile private var music: BluetoothA2dp? = null

    private val _access = MutableStateFlow<CodecAccess>(
        if (Build.VERSION.SDK_INT < 33) CodecAccess.TooOld else CodecAccess.Unavailable
    )
    val access = _access.asStateFlow()

    /** Whether the wanted codec has been asked for since the buds connected. */
    private var applied = false
    private val automation = CodecAutomation()
    private var switching: Job? = null
    private var askedAt = -SETTLE_MS

    init {
        if (Build.VERSION.SDK_INT >= 33) {
            scope.launch {
                buds.connection.collect {
                    applied = false
                    if (it is Connection.Ready) attach() else _access.value = CodecAccess.Unavailable
                }
            }
            ContextCompat.registerReceiver(context, object : BroadcastReceiver() {
                override fun onReceive(context: Context, intent: Intent) = refresh()
            }, IntentFilter().apply {
                addAction("android.bluetooth.a2dp.profile.action.CODEC_CONFIG_CHANGED")
                addAction(BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED)
            }, ContextCompat.RECEIVER_EXPORTED)
        }
    }

    private fun attach() {
        if (music != null) return update()
        if (!buds.canUseBluetooth) return
        adapter?.getProfileProxy(context, object : BluetoothProfile.ServiceListener {
            override fun onServiceConnected(profile: Int, proxy: BluetoothProfile) {
                music = proxy as BluetoothA2dp
                refresh()
            }
            override fun onServiceDisconnected(profile: Int) {
                music = null
                _access.value = CodecAccess.Unavailable
            }
        }, BluetoothProfile.A2DP)
    }

    fun refresh() { scope.launch { update() } }

    private fun update() {
        if (Build.VERSION.SDK_INT < 33) return
        val now = read()
        // The stream goes away for a moment while the codec changes.
        if (now == CodecAccess.Unavailable && _access.value is CodecAccess.Ready && settling() > 0 &&
            buds.connection.value is Connection.Ready) return
        _access.value = now
        val ready = _access.value as? CodecAccess.Ready ?: return
        if (settings.autoCodec && !applied) {
            applied = true
            val address = buds.address ?: return
            automation.next(address, ready.state, settings.ldac, SystemClock.elapsedRealtime())?.let(::change)
        }
    }

    /** How long until the last change has had time to take effect. */
    private fun settling() = askedAt + SETTLE_MS - SystemClock.elapsedRealtime()

    @RequiresApi(33)
    private fun read(): CodecAccess {
        val device = device() ?: return CodecAccess.Unavailable
        val proxy = music ?: return CodecAccess.Unavailable
        if (!buds.canUseBluetooth || buds.connection.value !is Connection.Ready) return CodecAccess.Unavailable
        if (!isCompanion(device)) return CodecAccess.NeedsApproval
        return try {
            val status = BluetoothA2dp::class.java.getMethod("getCodecStatus", BluetoothDevice::class.java)
                .invoke(proxy, device) as BluetoothCodecStatus?
            status?.let(::translate)?.let(CodecAccess::Ready) ?: CodecAccess.Unavailable
        } catch (e: ReflectiveOperationException) {
            Log.w(TAG, "Can't read the codec", e.cause ?: e)
            CodecAccess.Unavailable
        }
    }

    private fun device() = buds.address?.let { adapter?.getRemoteDevice(it) }

    @RequiresApi(33)
    private fun isCompanion(device: BluetoothDevice) = context.getSystemService(CompanionDeviceManager::class.java)
        ?.myAssociations.orEmpty().any { it.deviceMacAddress?.toString().equals(device.address, true) }

    /** Asks Android to link the buds to this app; [show] opens the system's dialog. */
    fun requestApproval(show: (IntentSender) -> Unit, onFailure: () -> Unit) {
        val address = buds.address
        val manager = context.getSystemService(CompanionDeviceManager::class.java)
        if (Build.VERSION.SDK_INT < 33 || address == null || manager == null) return onFailure()
        val request = AssociationRequest.Builder()
            .addDeviceFilter(BluetoothDeviceFilter.Builder().setAddress(address).build())
            .setSingleDevice(true)
            .build()
        manager.associate(request, context.mainExecutor, object : CompanionDeviceManager.Callback() {
            override fun onAssociationPending(intentSender: IntentSender) = show(intentSender)
            override fun onAssociationCreated(info: android.companion.AssociationInfo) = refresh()
            override fun onFailure(error: CharSequence?) {
                Log.w(TAG, "Not approved: $error")
                onFailure()
            }
        })
    }

    /** Turns "always the best" on or off, or changes what best means for LDAC. */
    fun setAuto(on: Boolean, ldac: LdacQuality = settings.ldac) {
        settings.autoCodec = on
        settings.ldac = ldac
        if (on) scope.launch {
            val ready = _access.value as? CodecAccess.Ready ?: return@launch
            applied = true
            ready.state.upgrade(ldac)?.let(::change)
        }
    }

    /** Changes the codec once the user has stopped tapping and any earlier change has settled. */
    fun set(choice: CodecChoice) { scope.launch { change(choice) } }

    private fun change(choice: CodecChoice) {
        if (Build.VERSION.SDK_INT < 33) return
        switching?.cancel()
        switching = scope.launch {
            delay(maxOf(400, settling()))
            if ((_access.value as? CodecAccess.Ready)?.state?.current == choice) return@launch
            askedAt = SystemClock.elapsedRealtime()
            ask(choice)
            // The broadcast tells us when it took effect; this covers a phone that refused silently.
            delay(SETTLE_MS)
            update()
        }
    }

    @RequiresApi(33)
    private fun ask(choice: CodecChoice) {
        val device = device() ?: return
        val config = BluetoothCodecConfig.Builder()
            .setCodecType(choice.type)
            .setCodecPriority(BluetoothCodecConfig.CODEC_PRIORITY_HIGHEST)
            .setSampleRate(RATES.entries.first { it.value == choice.rate }.key)
            .setBitsPerSample(BITS.entries.first { it.value == choice.bits }.key)
            .setChannelMode(BluetoothCodecConfig.CHANNEL_MODE_STEREO)
            .setCodecSpecific1(choice.ldac?.let { LDAC_BASE + it.ordinal } ?: 0)
            .build()
        try {
            BluetoothA2dp::class.java
                .getMethod("setCodecConfigPreference", BluetoothDevice::class.java, BluetoothCodecConfig::class.java)
                .invoke(music ?: return, device, config)
        } catch (e: ReflectiveOperationException) {
            Log.w(TAG, "Can't set the codec", e.cause ?: e)
        }
    }

    @RequiresApi(33)
    private fun translate(status: BluetoothCodecStatus): CodecState? {
        val now = status.codecConfig ?: return null
        val current = CodecChoice(
            now.codecType,
            RATES[now.sampleRate] ?: return null,
            BITS[now.bitsPerSample] ?: 16,
            // LDAC adapts by itself until told otherwise.
            if (now.codecType == Codec.LDAC) LdacQuality.entries.getOrElse((now.codecSpecific1 - LDAC_BASE).toInt()) { LdacQuality.ADAPTIVE } else null,
        )
        val options = status.codecsSelectableCapabilities.map { config ->
            Codec(
                config.codecType, nameOf(config),
                RATES.filterKeys { it and config.sampleRate != 0 }.values.toList(),
                BITS.filterKeys { it and config.bitsPerSample != 0 }.values.toList(),
            )
        }
        return CodecState(current, options)
    }

    @RequiresApi(33)
    private fun nameOf(config: BluetoothCodecConfig) = when (config.codecType) {
        Codec.SBC -> "SBC"
        Codec.AAC -> "AAC"
        Codec.APTX -> "aptX"
        Codec.APTX_HD -> "aptX HD"
        Codec.LDAC -> "LDAC"
        // Phone makers add their own, and only the description says which.
        else -> Regex("codecName:([^,}]+)").find(config.toString())?.groupValues?.get(1)?.trim() ?: "Codec ${config.codecType}"
    }

    private companion object {
        const val TAG = "OpenBuds"
        const val LDAC_BASE = 1000L
        const val SETTLE_MS = 3000L
        val RATES = mapOf(1 to 44_100, 2 to 48_000, 4 to 88_200, 8 to 96_000, 16 to 176_400, 32 to 192_000)
        val BITS = mapOf(1 to 16, 2 to 24, 4 to 32)
    }
}
