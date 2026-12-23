package com.openbuds.app.core

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/** One live conversation with a pair of buds over any byte stream. */
class BudsSession(
    private val input: InputStream,
    private val output: OutputStream,
    private val protocol: BudsProtocol,
    private val replyTimeoutMs: Long = 2000,
) {
    private class Waiter(val replyId: Int, val result: CompletableDeferred<Int> = CompletableDeferred())

    /** What the buds have told us, and the changes they haven't answered yet, oldest first. */
    private var told = BudsState()
    private val pending = mutableListOf<BudsCommand>()

    private val _state = MutableStateFlow(BudsState())
    /** Shows a change straight away, before the buds have confirmed it. */
    val state = _state.asStateFlow()

    private val _events = MutableSharedFlow<BudsEvent>(extraBufferCapacity = 16)
    val events = _events.asSharedFlow()

    private val turn = Mutex()
    private val commands = Mutex()

    @Volatile
    private var waiter: Waiter? = null

    /** Reads until the stream closes. Close the stream to stop it. */
    suspend fun readLoop() = withContext(Dispatchers.IO) {
        val buffer = ByteArray(2048)
        try {
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                protocol.feed(buffer, count).forEach(::handle)
            }
        } catch (_: IOException) {
            // The normal way a Bluetooth socket ends.
        }
    }

    private fun handle(frame: Frame) {
        val decoded = synchronized(pending) {
            protocol.decode(told, frame).also { told = it.state; show() }
        }
        decoded.event?.let { _events.tryEmit(it) }
        waiter?.takeIf { it.replyId == frame.id }?.result?.complete(decoded.status)
    }

    /** Returns false if the other end doesn't speak this protocol. */
    suspend fun handshake(): Boolean {
        protocol.handshake.forEachIndexed { i, step ->
            val answer = step(_state.value)?.let { ask(it) }
            if (i == 0 && answer == null) return false
        }
        return true
    }

    private fun show() { _state.value = pending.fold(told) { state, command -> state.expecting(command) } }

    /**
     * Applies a change and re-reads it. Returns 0 on success, the buds' refusal code,
     * or null if they didn't answer. The old state is restored when a change fails.
     */
    suspend fun send(command: BudsCommand): Int? {
        // Listed by identity, as the same change can be waiting twice.
        synchronized(pending) { pending += command; show() }
        try {
            return commands.withLock { exchange(command) }
        } finally {
            synchronized(pending) { pending.removeAt(pending.indexOfFirst { it === command }); show() }
        }
    }

    private suspend fun exchange(command: BudsCommand): Int? {
        val now = synchronized(pending) {
            val later = pending.drop(pending.indexOfFirst { it === command } + 1)
            // Quick taps: only the last one matters.
            if (later.any { it.replaces(command) }) return 0
            told
        }
        val exchange = protocol.encode(command, now)
        var status: Int? = 0
        for (write in exchange.writes) {
            status = ask(write)
            if (status != 0) break
        }
        if (status == 0) synchronized(pending) { told = told.expecting(command) }
        exchange.reads.forEach { ask(it) }
        return status
    }

    /** The reply's status, or null for no answer. */
    private suspend fun ask(request: Request): Int? = turn.withLock {
        repeat(request.attempts) {
            val mine = Waiter(request.replyId)
            waiter = mine
            try {
                withContext(Dispatchers.IO) {
                    output.write(protocol.frame(request))
                    output.flush()
                }
                withTimeoutOrNull(replyTimeoutMs) { mine.result.await() }?.let { return@withLock it }
            } catch (_: IOException) {
                return@withLock null
            } finally {
                waiter = null
            }
        }
        null
    }
}
