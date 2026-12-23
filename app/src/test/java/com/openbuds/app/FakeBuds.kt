package com.openbuds.app

import com.openbuds.app.core.Frame
import com.openbuds.app.core.oppo.OppoCodec
import com.openbuds.app.core.oppo.OppoProtocol
import java.io.Closeable
import java.io.InputStream
import java.io.OutputStream
import java.util.concurrent.LinkedBlockingQueue

/** Simulated buds that answer the real wire protocol. */
class FakeBuds(private val silent: Set<Int> = emptySet(), private val capabilities: List<Int> = listOf(5, 9, 10, 19, 26, 29, 34, 38)) : Closeable {
    private val codec = OppoCodec()
    private val outbox = LinkedBlockingQueue<ByteArray>()
    private var anc = 0x08
    private val switches = mutableMapOf(0x18 to 1, 0x06 to 0, 0x11 to 0, 0x0b to 0, 0x1d to 1, 0x1b to 0)
    private var eq = 0
    private var bass = 3
    private val customEqs = mutableListOf<List<Int>>()

    /** Raw payloads of every message received, by command. */
    val received = java.util.concurrent.CopyOnWriteArrayList<Pair<Int, List<Int>>>()
    private val touch = linkedMapOf(
        0x010201 to 0x01, 0x010301 to 0x05, 0x010401 to 0x08,
        0x020201 to 0x01, 0x020301 to 0x06, 0x020401 to 0x08,
    )


    val input = object : InputStream() {
        private var chunk = ByteArray(0)
        private var at = 0
        private var ended = false

        private fun fill(): Boolean {
            if (at < chunk.size) return true
            if (ended) return false
            chunk = outbox.take()
            at = 0
            ended = chunk.isEmpty()
            return !ended
        }

        override fun read() = if (fill()) chunk[at++].toInt() and 0xff else -1

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (!fill()) return -1
            val n = minOf(len, chunk.size - at)
            chunk.copyInto(b, off, at, at + n)
            at += n
            return n
        }
    }

    val output = object : OutputStream() {
        override fun write(b: Int) = write(byteArrayOf(b.toByte()), 0, 1)
        override fun write(b: ByteArray, off: Int, len: Int) {
            codec.feed(b.copyOfRange(off, off + len), len).forEach(::answer)
        }
    }

    fun event(vararg payload: Int) = send(OppoProtocol.EVENT, *payload)

    override fun close() {
        outbox.put(ByteArray(0))
    }

    private fun send(id: Int, vararg payload: Int) {
        outbox.put(codec.encode(id, ByteArray(payload.size) { payload[it].toByte() }))
    }

    private fun answer(frame: Frame) {
        val p = IntArray(frame.payload.size) { frame.payload[it].toInt() and 0xff }
        received += frame.id to p.toList()
        if (frame.id in silent) return
        val reply = when (frame.id) {
            OppoProtocol.BATTERY -> intArrayOf(0, 3, 1, 85, 2, 80, 3, 64 or 0x80)
            OppoProtocol.EAR_STATUS -> intArrayOf(0, 2, 1, 3, 2, 3)
            OppoProtocol.FIRMWARE -> intArrayOf(0, 3) + "1,2,1.1.0.75,2,2,1.1.0.75,3,2,001".map { it.code }
            OppoProtocol.ANC_GET -> intArrayOf(0, p[0], 1, anc)
            OppoProtocol.ANC_SET -> { anc = p[2]; intArrayOf(0) }
            OppoProtocol.SWITCH_GET -> p.drop(1).filter { it in switches }.let { ids ->
                intArrayOf(0, ids.size) + ids.flatMap { listOf(it, switches.getValue(it)) }
            }
            OppoProtocol.SWITCH_SET -> { switches[p[0]] = p[1]; intArrayOf(0) }
            OppoProtocol.TOUCH_GET -> intArrayOf(0, touch.size) + touch.flatMap { (slot, action) ->
                listOf(slot shr 16, slot and 0xff, slot shr 8 and 0xff, action)
            }
            OppoProtocol.TOUCH_SET -> { touch[(p[1] shl 16) or (p[3] shl 8) or p[2]] = p[4]; intArrayOf(0) }
            OppoProtocol.CAPABILITIES -> intArrayOf(0) + IntArray(8) { byte ->
                (0..7).sumOf { if (byte * 8 + it in capabilities) 1 shl it else 0 }
            }
            OppoProtocol.TOPICS_GET -> intArrayOf(0, 7, 1, 2, 3, 4, 5, 8, 0x0b)
            OppoProtocol.EQ_GET -> intArrayOf(0, eq)
            OppoProtocol.EQ_SET -> { eq = p[0]; intArrayOf(0) }
            OppoProtocol.BASS_GET -> intArrayOf(0, 0xfb, 5, bass)
            OppoProtocol.BASS_SET -> { bass = p[2]; intArrayOf(0) }
            OppoProtocol.CUSTOM_EQ_GET -> intArrayOf(0, customEqs.size) + customEqs.flatten()
            OppoProtocol.CUSTOM_EQ_SET -> {
                // Stored as selected flag, min, max, id, then the rest unchanged.
                if (p[0] == 1) { eq = 4 + customEqs.size; customEqs += listOf(1, p[1], p[2], eq) + p.drop(4) }
                if (p[0] == 2) { eq = p[3]; customEqs[eq - 4] = listOf(1) + p.drop(1) }
                if (p[0] == 3) { customEqs.removeAt(p[3] - 4); eq = 0 }
                intArrayOf(0, eq)
            }
            else -> intArrayOf(0)
        }
        send(frame.id or OppoProtocol.REPLY, *reply)
    }
}
