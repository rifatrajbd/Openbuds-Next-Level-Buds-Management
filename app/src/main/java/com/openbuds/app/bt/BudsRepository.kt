package com.openbuds.app.bt

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothClass
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import com.openbuds.app.Settings
import com.openbuds.app.core.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID

sealed interface Connection {
    data object None : Connection
    data class Connecting(val name: String) : Connection
    data class Ready(val name: String, val model: BudsModel) : Connection
    data class Failed(val name: String, val address: String, val reason: String) : Connection
}

data class PairedDevice(val name: String, val address: String, val model: BudsModel?)

@SuppressLint("MissingPermission") // Every entry point checks canUseBluetooth first.
class BudsRepository(private val context: Context, private val settings: Settings) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _connection = MutableStateFlow<Connection>(Connection.None)
    val connection = _connection.asStateFlow()

    private val _state = MutableStateFlow(BudsState())
    val state = _state.asStateFlow()

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val messages = _messages.asSharedFlow()

    private val _events = MutableSharedFlow<BudsEvent>(extraBufferCapacity = 16)
    val events = _events.asSharedFlow()

    private var job: Job? = null
    /** The buds we're connected or connecting to. */
    var address: String? = null
        private set
    private var session: BudsSession? = null
    private var explain: (Int?) -> String = { "" }

    private val adapter get() = context.getSystemService(BluetoothManager::class.java)?.adapter

    val canUseBluetooth
        get() = Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
            context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED

    val bluetoothOn get() = adapter?.isEnabled == true

    /** Paired audio devices, supported ones first. */
    fun paired(): List<PairedDevice> {
        if (!canUseBluetooth || !bluetoothOn) return emptyList()
        return adapter?.bondedDevices.orEmpty()
            .filter { it.bluetoothClass?.majorDeviceClass == BluetoothClass.Device.Major.AUDIO_VIDEO || modelOf(it) != null }
            .map { PairedDevice(nameOf(it), it.address, modelOf(it)) }
            .sortedWith(compareBy({ it.model == null }, { it.name.lowercase() }))
    }

    fun adopt(address: String) {
        settings.adopted += address
    }

    fun modelOf(device: BluetoothDevice): BudsModel? {
        val name = nameOf(device)
        // The original name survives a rename made on the phone.
        return Catalog.match(device.name.orEmpty()) ?: Catalog.match(name)
            ?: if (device.address in settings.adopted) Catalog.genericRealme(name) else null
    }

    private fun nameOf(device: BluetoothDevice): String {
        val alias = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) device.alias else null
        return alias ?: device.name ?: device.address
    }

    /** Call through [BudsService] so the connection outlives the UI. */
    fun connect(target: String) {
        val busy = job?.isActive == true && address == target
        if (busy || !canUseBluetooth) return
        val device = adapter?.getRemoteDevice(target) ?: return
        val model = modelOf(device) ?: return
        val name = nameOf(device)
        settings.lastBuds = target
        start(target, name) {
            var failures = 0
            while (failures < RETRY_DELAYS_MS.size) {
                delay(RETRY_DELAYS_MS[failures])
                _connection.value = Connection.Connecting(name)
                val worked = model.protocol().services.any { service ->
                    val protocol = model.protocol()
                    val socket = openSocket(device, service) ?: return@any false
                    converse(socket.inputStream, socket.outputStream, socket, protocol, Connection.Ready(name, model))
                }
                failures = if (worked) 1 else failures + 1
            }
            _connection.value = Connection.Failed(
                name, target,
                if (bluetoothOn) "Take the buds out of the case, and close realme Link if it's running." else "Bluetooth is off."
            )
        }
    }

    fun disconnect() {
        job?.cancel()
        job = null
        address = null
        clear()
    }

    fun disconnected(target: String) {
        if (address == target) disconnect()
    }

    fun sendFromAnywhere(command: BudsCommand) {
        scope.launch { send(command) }
    }

    fun send(command: BudsCommand) {
        val ready = _connection.value as? Connection.Ready ?: return
        val session = session ?: return
        ready.model.blockedReason(command, session.state.value)?.let { return refuse(command, it) }
        scope.launch {
            val status = session.send(command)
            // Closing the link already shows that we're reconnecting.
            if (status != 0 && this@BudsRepository.session === session) refuse(command, explain(status))
        }
    }

    private fun refuse(command: BudsCommand, message: String) {
        _messages.tryEmit(message)
        _events.tryEmit(BudsEvent.Refused(command, message))
    }

    private fun start(target: String?, name: String, block: suspend CoroutineScope.() -> Unit) {
        val previous = job
        previous?.cancel()
        clear()
        address = target
        _connection.value = Connection.Connecting(name)
        job = scope.launch {
            previous?.join()
            block()
        }
    }

    private fun clear() {
        session = null
        _state.value = BudsState()
        _connection.value = Connection.None
    }

    /** Runs until the link drops. Returns false if these buds never answered. */
    private suspend fun converse(
        input: InputStream, output: OutputStream, link: Closeable, protocol: BudsProtocol, ready: Connection.Ready,
    ): Boolean = coroutineScope {
        val current = BudsSession(input, output, protocol)
        val closer = launch(start = CoroutineStart.UNDISPATCHED) {
            // Closing the link is the only way to unblock a pending read.
            try { awaitCancellation() } finally { close(link) }
        }
        val mirror = launch { current.state.collect { _state.value = it } }
        val news = launch { current.events.collect { _events.emit(it) } }
        var worked = false
        val talk = launch {
            // The first question decides whether this is the right service.
            launch {
                current.state.first { it.hasBattery }
                worked = true
                session = current
                explain = protocol::explain
                _connection.value = ready
            }
            if (!current.handshake()) closer.cancel()
        }
        current.readLoop()
        talk.cancel()
        mirror.cancel()
        news.cancel()
        closer.cancel()
        session = null
        _state.value = BudsState()
        worked
    }

    private suspend fun openSocket(device: BluetoothDevice, service: UUID) = withContext(Dispatchers.IO) {
        val socket = try {
            device.createRfcommSocketToServiceRecord(service)
        } catch (e: IOException) {
            return@withContext null
        }
        try {
            socket.connect()
            ensureActive()
            socket
        } catch (e: IOException) {
            Log.i(TAG, "Service $service unavailable: ${e.message}")
            close(socket)
            null
        } catch (e: CancellationException) {
            close(socket)
            throw e
        }
    }

    private fun close(link: Closeable) {
        try { link.close() } catch (_: IOException) { }
    }

    private companion object {
        const val TAG = "OpenBuds"
        val RETRY_DELAYS_MS = longArrayOf(0, 2_000, 5_000)
    }
}
