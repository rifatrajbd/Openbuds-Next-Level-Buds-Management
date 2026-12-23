package com.openbuds.app.core.oppo

import com.openbuds.app.core.*
import java.io.ByteArrayOutputStream
import java.util.UUID

/**
 * The protocol shared by realme and Oppo buds.
 *
 * Frame: AA, LEB128 length, 2 flag bytes, u16 command, u8 sequence, u16 payload length, payload.
 * Integers are little-endian. A reply's command is the request's with the top bit set, and
 * its payload starts with a status byte where 0 means OK.
 *
 * [knownLevels] are the ANC strengths of a known model; other strengths are added when seen.
 */
class OppoProtocol(private val knownLevels: List<AncLevel>) : BudsProtocol {
    /**
     * The control service first: it is unambiguous. Never connect by channel number,
     * because a neighbouring channel on some buds writes firmware.
     */
    override val services = listOf(VENDOR, SPP)

    private val codec = OppoCodec()

    /** Bit field of command groups the buds accept, or null if they didn't say. */
    private var capabilities: ByteArray? = null
    private var topics: List<Int>? = null

    private fun has(bit: Int) = capabilities?.let { it.u8(bit / 8).coerceAtLeast(0) shr (bit % 8) and 1 == 1 }
    private fun maybe(bit: Int) = has(bit) != false

    override val handshake: List<(BudsState) -> Request?> = listOf(
        { request(BATTERY) },
        { probe(CAPABILITIES) },
        { probe(EAR_STATUS) },
        { probe(ANC_GET, ANC_MODE, 1) },
        // Long lists make some buds drop the link, so ask in two halves.
        { switches(Toggle.entries.take(5)) },
        { switches(Toggle.entries.drop(5)) },
        { if (maybe(BIT_EQ)) probe(EQ_GET) else null },
        { if (maybe(BIT_CUSTOM_EQ)) probe(CUSTOM_EQ_GET) else null },
        { if (maybe(BIT_BASS_BANDS)) probe(BASS_BANDS_GET) else null },
        { s -> if (s.bass.isEmpty() && maybe(BIT_BASS)) probe(BASS_GET) else null },
        { s -> if (Toggle.DUAL_DEVICE in s.toggles && maybe(BIT_HOSTS)) probe(HOSTS_GET) else null },
        { probe(TOUCH_GET, 0x02, 0x03, 0x01) },
        { probe(FIRMWARE) },
        { probe(TOPICS_GET) },
        {
            val wanted = listOf(
                TOPIC_BATTERY, TOPIC_EARS, TOPIC_ANC, TOPIC_FIT, TOPIC_GAME, TOPIC_HOSTS, TOPIC_HEARING, TOPIC_CALIBRATION
            )
            val offered = topics?.let { wanted.intersect(it.toSet()) }?.ifEmpty { null } ?: wanted.take(3)
            probe(SUBSCRIBE, offered.size, *offered.toIntArray())
        },
    )

    override fun encode(command: BudsCommand, state: BudsState): Exchange = when (command) {
        is BudsCommand.SetNoise -> {
            val value = when (command.mode) {
                NoiseMode.OFF -> 0x01
                NoiseMode.TRANSPARENCY -> 0x02
                NoiseMode.ANC -> levelCode(
                    (command.level ?: state.ancLevel).takeIf { state.ancLevels.isNotEmpty() } ?: AncLevel.HIGH
                )
            }
            exchange(request(ANC_SET, ANC_MODE, 1, value), request(ANC_GET, ANC_MODE, 1))
        }
        is BudsCommand.SetToggle -> {
            val code = switchCode(command.toggle)
            exchange(
                request(SWITCH_SET, code, if (command.on) 1 else 0),
                request(SWITCH_GET, 1, code),
                if (command.toggle == Toggle.DUAL_DEVICE) probe(HOSTS_GET) else null,
            )
        }
        is BudsCommand.SetTouch -> {
            val gesture = gestureCode(command.slot.gesture)
            exchange(
                request(
                    TOUCH_SET, 1, sideCode(command.slot.side),
                    gesture and 0xff, gesture shr 8, actionCode(command.action)
                ),
                request(TOUCH_GET, 0x02, 0x03, 0x01),
            )
        }
        is BudsCommand.SelectEq -> {
            val custom = state.customEqs?.firstOrNull { it.id == command.id }
            // Presets also move the bass bands.
            exchange(
                if (custom != null) customEq(EQ_SAVE, custom) else request(EQ_SET, command.id),
                request(EQ_GET), *bassReads(state)
            )
        }
        is BudsCommand.SaveEq -> exchange(
            customEq(if (command.eq.id == 0) EQ_CREATE else EQ_SAVE, command.eq), request(CUSTOM_EQ_GET), request(EQ_GET)
        )
        is BudsCommand.DeleteEq -> exchange(
            customEq(EQ_DELETE, command.eq), request(CUSTOM_EQ_GET), request(EQ_GET)
        )
        is BudsCommand.SetBass -> {
            val b = command.band
            val value = listOf(b.min, b.max, b.level) + if (b.band == 0) emptyList() else listOf(b.band)
            exchange(request(BASS_SET, *value.toIntArray()), *bassReads(state))
        }
        is BudsCommand.ManageHost -> exchange(
            once(HOSTS_SET, 1, *mac(command.address), command.action.ordinal), probe(HOSTS_GET)
        )
        is BudsCommand.FindBuds -> exchange(request(FIND, if (command.ring) 1 else 0))
        is BudsCommand.FitTest -> exchange(once(FIT_TEST, if (command.on) 1 else 0))
        is BudsCommand.CalibrateAnc -> exchange(once(CALIBRATE, if (command.on) 1 else 3))
        is BudsCommand.HearingTest ->
            if (command.on) exchange(once(HEARING_TEST, 2, 1))
            else Exchange(listOf(once(HEARING_DATA, 4), once(HEARING_TEST, 2, 0)))
        is BudsCommand.PlayTone -> Exchange(
            listOf(once(HEARING_DATA, 4), once(HEARING_DATA, 3, 1, sideCode(command.side), command.tone, command.level))
        )
        is BudsCommand.SaveHearing -> {
            val levels = command.levels.flatMapIndexed { i, level -> listOf(i / 6 + 1, i % 6 + 1, level) }
            val id = List(4) { command.id shr (24 - 8 * it) }
            val name = command.name.map { it.code }
            val code = switchCode(Toggle.GOLDEN_SOUND)
            Exchange(
                listOf(
                    request(HEARING_DATA, 3, command.levels.size, *(levels + id + name).toIntArray()),
                    request(SWITCH_SET, code, 1),
                ),
                listOf(request(SWITCH_GET, 1, code)),
            )
        }
    }

    override fun frame(request: Request) = codec.encode(request.id, request.payload)
    override fun feed(bytes: ByteArray, length: Int) = codec.feed(bytes, length)

    override fun explain(status: Int?) = when (status) {
        null -> "The buds didn't answer"
        2 -> "The buds can't change that right now"
        8, 9 -> "Pause your music and try again"
        15 -> "Another connected device is using the buds"
        else -> "The buds didn't accept that"
    }

    override fun decode(state: BudsState, frame: Frame): Decoded {
        val p = frame.payload
        if (frame.id and REPLY == 0) return push(state, frame.id, p)
        if (p.u8(0) != 0) return Decoded(state, status = p.u8(0))
        return Decoded(
            when (frame.id and REPLY.inv()) {
                CAPABILITIES -> {
                    capabilities = p.copyOfRange(1, p.size)
                    state.copy(abilities = abilities())
                }
                TOPICS_GET -> state.also { topics = p.drop(2).map { it.toInt() and 0xff } }
                BATTERY -> battery(state, p)
                EAR_STATUS -> ears(state, p)
                ANC_GET -> anc(state, p)
                SWITCH_GET -> switches(state, p, 1)
                TOUCH_GET -> touch(state, p)
                FIRMWARE -> state.copy(firmware = firmware(p))
                EQ_GET -> if (p.size >= 2) state.copy(eq = p.u8(1)) else state
                CUSTOM_EQ_GET -> customEqs(state, p, 1)
                BASS_GET -> if (p.size >= 4) state.copy(bass = listOf(BassBand(p.u8(4).coerceAtLeast(0), p.s8(1), p.s8(2), p.s8(3)))) else state
                BASS_BANDS_GET -> state.copy(
                    bass = (2..p.size - 4 step 4).map { BassBand(p.u8(it + 3), p.s8(it), p.s8(it + 1), p.s8(it + 2)) }
                )
                HOSTS_GET -> hosts(state, p)
                else -> state
            }
        )
    }

    private fun push(state: BudsState, id: Int, p: ByteArray): Decoded = when (id) {
        EVENT -> when (p.u8(0)) {
            TOPIC_BATTERY -> Decoded(battery(state, p))
            TOPIC_EARS -> Decoded(ears(state, p))
            TOPIC_ANC -> Decoded(anc(state, p))
            // Some buds put two extra bytes before the value.
            TOPIC_GAME -> Decoded(if (p.size >= 2) state.with(Toggle.GAME_MODE, p.u8(p.size - 1) == 1) else state)
            TOPIC_HOSTS -> Decoded(hosts(state, p))
            TOPIC_FIT -> Decoded(state, event = fit(p))
            TOPIC_HEARING -> Decoded(state, event = hearing(p))
            TOPIC_CALIBRATION -> Decoded(state, event = BudsEvent.CalibrationResult(calibration(p.u8(1))))
            else -> Decoded(state)
        }
        SWITCHES_CHANGED -> Decoded(switches(state, p, 0))
        EQ_CHANGED -> Decoded(if (p.isNotEmpty()) state.copy(eq = p.u8(0)) else state)
        CUSTOM_EQ_CHANGED -> Decoded(customEqs(state, p, 0))
        BASS_CHANGED -> Decoded(
            if (p.size < 3) state else state.copy(bass = state.bass.map {
                if (it.band == p.u8(3).coerceAtLeast(0) || state.bass.size == 1) it.copy(level = p.s8(2)) else it
            })
        )
        else -> Decoded(state)
    }

    private fun abilities() = buildSet {
        if (has(BIT_FIND) == true) add(Ability.FIND)
        if (has(BIT_FIT) == true) add(Ability.FIT_TEST)
        if (has(BIT_HEARING) == true) add(Ability.HEARING_TEST)
        if (has(BIT_CALIBRATE) == true) add(Ability.EAR_CALIBRATION)
    }

    private fun battery(state: BudsState, p: ByteArray): BudsState {
        val found = arrayOfNulls<Battery>(3)
        for (i in 2 until p.size - 1 step 2) {
            val index = p.u8(i) - 1
            if (index !in 0..2) continue
            val level = p.u8(i + 1) and 0x7f
            // An unreachable case reports 0%.
            if (index == 2 && level == 0) continue
            found[index] = Battery(level.coerceAtMost(100), p.u8(i + 1) and 0x80 != 0)
        }
        return state.copy(left = found[0], right = found[1], case = found[2])
    }

    private fun ears(state: BudsState, p: ByteArray): BudsState {
        var next = state
        for (i in 2 until p.size - 1 step 2) {
            val ear = when (p.u8(i + 1)) {
                0, 4 -> EarState.IN_CASE
                1, 5 -> EarState.OUT_OF_EAR
                3, 7 -> EarState.IN_EAR
                else -> null
            }
            when (p.u8(i)) {
                1 -> next = next.copy(leftEar = ear)
                2 -> next = next.copy(rightEar = ear)
            }
        }
        return next
    }

    /** Status or topic, type, optional count, value. */
    private fun anc(state: BudsState, p: ByteArray): BudsState {
        if (p.size !in 3..4) return state
        val value = p.u8(p.size - 1)
        val level = levelOf(value)
        if (p.u8(1) != ANC_MODE) return state
        val levels = state.ancLevels.ifEmpty { knownLevels }
        return when {
            value == 0x01 -> state.copy(noiseMode = NoiseMode.OFF, ancLevels = levels)
            value == 0x02 -> state.copy(noiseMode = NoiseMode.TRANSPARENCY, ancLevels = levels)
            level != null -> state.copy(
                noiseMode = NoiseMode.ANC,
                ancLevel = level,
                // "High" doubles as plain "on", so only the other values prove there are levels.
                ancLevels = if (levels.isEmpty() && level != AncLevel.HIGH) AncLevel.entries.toList() else levels,
            )
            else -> state
        }
    }

    private fun switches(state: BudsState, p: ByteArray, start: Int): BudsState {
        var next = state
        for (i in 0 until p.u8(start)) {
            val at = start + 1 + 2 * i
            if (at + 1 >= p.size) break
            val toggle = Toggle.entries.firstOrNull { switchCode(it) == p.u8(at) } ?: continue
            next = next.with(toggle, p.u8(at + 1) == 1)
        }
        return next
    }

    private fun customEqs(state: BudsState, p: ByteArray, start: Int): BudsState {
        val found = mutableListOf<CustomEq>()
        var selected: Int? = null
        var at = start + 1
        repeat(p.u8(start).coerceAtLeast(0)) {
            val nameEnd = at + 5 + p.u8(at + 4)
            val bandCount = p.u8(nameEnd)
            val end = nameEnd + 1 + 3 * bandCount
            if (at + 4 >= p.size || bandCount < 0 || end > p.size) return@repeat
            val id = p.u8(at + 3)
            if (p.u8(at) == 1) selected = id
            found += CustomEq(
                id, String(p, at + 5, nameEnd - at - 5), p.s8(at + 1), p.s8(at + 2),
                List(bandCount) { b -> (nameEnd + 1 + 3 * b).let { EqBand(p.u16(it), p.s8(it + 2)) } }
            )
            at = end
        }
        return state.copy(customEqs = found, eq = selected ?: state.eq)
    }

    private fun hosts(state: BudsState, p: ByteArray): BudsState {
        val found = mutableListOf<HostDevice>()
        var at = 2
        repeat(p.u8(1).coerceAtLeast(0)) {
            val nameLength = p.u8(at + 9)
            if (nameLength < 0 || at + 10 + nameLength > p.size) return@repeat
            found += HostDevice(
                address = (5 downTo 0).joinToString(":") { "%02X".format(p.u8(at + it)) },
                name = String(p, at + 10, nameLength),
                connected = p.u8(at + 7) == 2,
                isThisPhone = p.u8(at + 8) and 1 == 1,
            )
            at += 10 + nameLength
        }
        return state.copy(hosts = found)
    }

    private fun touch(state: BudsState, p: ByteArray): BudsState {
        val found = LinkedHashMap<TouchSlot, TouchAction>()
        for (i in 2..p.size - 4 step 4) {
            val side = Side.entries.firstOrNull { sideCode(it) == p.u8(i) } ?: continue
            val gesture = Gesture.entries.firstOrNull { gestureCode(it) == p.u16(i + 1) } ?: continue
            val action = TouchAction.entries.firstOrNull { actionCode(it) == p.u8(i + 3) } ?: continue
            found[TouchSlot(side, gesture)] = action
        }
        return state.copy(touch = found)
    }

    /** Comma-separated triples of part, type, version. Type 2 is firmware. */
    private fun firmware(p: ByteArray): String {
        val text = String(p, minOf(2, p.size), maxOf(0, p.size - 2)).trim { it <= ' ' }
        val versions = text.split(",").chunked(3)
            .filter { it.size == 3 && it[1] == "2" }.sortedBy { it[0] }.map { it[2] }
        // realme repeats one full version per part; Oppo gives one number per part.
        return versions.firstOrNull { "." in it } ?: versions.joinToString(".").ifEmpty { text }
    }

    private fun fit(p: ByteArray): BudsEvent {
        val results = (1 until p.size - 1 step 2).associate {
            p.u8(it) to when (p.u8(it + 1)) {
                0 -> Fit.FAIR
                1 -> Fit.GOOD
                6 -> Fit.POOR
                else -> Fit.UNKNOWN
            }
        }
        return BudsEvent.FitResult(results[1], results[2])
    }

    private fun hearing(p: ByteArray): BudsEvent? = when (p.u8(2)) {
        1, 3 -> BudsEvent.HearingInterrupted(Interruption.AUDIO_PLAYING)
        5 -> BudsEvent.HearingInterrupted(Interruption.BUD_REMOVED)
        7 -> BudsEvent.HearingInterrupted(Interruption.FAILED)
        else -> null
    }

    private fun calibration(code: Int) = Calibration.entries.getOrElse(code) { Calibration.FAILED }

    private fun customEq(action: Int, eq: CustomEq): Request {
        val name = eq.name.toByteArray().map { it.toInt() }
        val bands = eq.bands.flatMap { listOf(it.frequency and 0xff, it.frequency shr 8, it.gain) }
        val payload = listOf(action, eq.min, eq.max, eq.id, name.size) + name + eq.bands.size + bands
        // Repeating a create would make two.
        return once(CUSTOM_EQ_SET, *payload.toIntArray())
    }

    private fun bassReads(state: BudsState): Array<Request> = when {
        state.bass.isEmpty() -> emptyArray()
        state.bass.size == 1 && state.bass[0].band == 0 -> arrayOf(probe(BASS_GET))
        else -> arrayOf(probe(BASS_BANDS_GET))
    }

    private fun mac(address: String) = address.split(":").map { it.toInt(16) }.reversed().toIntArray()

    private fun switches(toggles: List<Toggle>) =
        probe(SWITCH_GET, toggles.size, *toggles.map(::switchCode).toIntArray())

    private fun BudsState.with(toggle: Toggle, on: Boolean) = copy(toggles = toggles + (toggle to on))

    private fun exchange(write: Request, vararg reads: Request?) = Exchange(listOf(write), reads.filterNotNull())

    private fun request(id: Int, vararg payload: Int) = Request(id, bytes(payload), id or REPLY)

    /** A question the buds may not understand, so don't insist. */
    private fun probe(id: Int, vararg payload: Int) = Request(id, bytes(payload), id or REPLY, attempts = 2)

    /** Something that must not happen twice. */
    private fun once(id: Int, vararg payload: Int) = Request(id, bytes(payload), id or REPLY, attempts = 1)

    private fun bytes(values: IntArray) = ByteArray(values.size) { values[it].toByte() }

    companion object {
        val SPP: UUID = UUID.fromString("00001101-0000-1000-8000-00805f9b34fb")
        val VENDOR: UUID = UUID.fromString("0000079a-d102-11e1-9b23-00025b00a5a5")

        const val REPLY = 0x8000
        const val CAPABILITIES = 0x0100
        const val FIRMWARE = 0x0105
        const val BATTERY = 0x0106
        const val TOUCH_GET = 0x0108
        const val EAR_STATUS = 0x0109
        const val ANC_GET = 0x010c
        const val SWITCH_GET = 0x010d
        const val EQ_GET = 0x010f
        const val HOSTS_GET = 0x0112
        const val CUSTOM_EQ_GET = 0x0122
        const val BASS_GET = 0x0124
        const val BASS_BANDS_GET = 0x012c
        const val TOPICS_GET = 0x0200
        const val EVENT = 0x0204
        const val SUBSCRIBE = 0x0205
        const val FIND = 0x0400
        const val TOUCH_SET = 0x0401
        const val SWITCH_SET = 0x0403
        const val ANC_SET = 0x0404
        const val FIT_TEST = 0x0405
        const val EQ_SET = 0x0406
        const val HOSTS_SET = 0x040b
        const val HEARING_TEST = 0x040d
        const val HEARING_DATA = 0x040e
        const val CALIBRATE = 0x0412
        const val CUSTOM_EQ_SET = 0x0418
        const val BASS_SET = 0x041b
        const val SWITCHES_CHANGED = 0x0503
        const val EQ_CHANGED = 0x0504
        const val CUSTOM_EQ_CHANGED = 0x0506
        const val BASS_CHANGED = 0x0508

        const val EQ_CREATE = 1
        const val EQ_SAVE = 2
        const val EQ_DELETE = 3

        const val ANC_MODE = 1

        const val TOPIC_BATTERY = 0x01
        const val TOPIC_EARS = 0x02
        const val TOPIC_ANC = 0x03
        const val TOPIC_FIT = 0x04
        const val TOPIC_GAME = 0x05
        const val TOPIC_HOSTS = 0x06
        const val TOPIC_HEARING = 0x08
        const val TOPIC_CALIBRATION = 0x0b

        const val BIT_FIND = 5
        const val BIT_FIT = 9
        const val BIT_EQ = 10
        const val BIT_HEARING = 19
        const val BIT_CALIBRATE = 26
        const val BIT_HOSTS = 29
        const val BIT_CUSTOM_EQ = 34
        const val BIT_BASS = 38
        const val BIT_BASS_BANDS = 54

        fun switchCode(toggle: Toggle) = when (toggle) {
            Toggle.WEAR -> 0x04
            Toggle.GAME_MODE -> 0x06
            Toggle.VOICE -> 0x09
            Toggle.GOLDEN_SOUND -> 0x0b
            Toggle.EAR_ANC -> 0x0c
            Toggle.DUAL_DEVICE -> 0x11
            Toggle.HI_RES -> 0x18
            Toggle.WIND -> 0x1a
            Toggle.SPATIAL -> 0x1b
            Toggle.DYNAMIC_BASS -> 0x1d
        }

        fun levelCode(level: AncLevel) = when (level) {
            AncLevel.LOW -> 0x04
            AncLevel.HIGH -> 0x08
            AncLevel.NORMAL -> 0x10
            AncLevel.DYNAMIC -> 0x20
        }

        fun levelOf(code: Int) = AncLevel.entries.firstOrNull { levelCode(it) == code }

        fun sideCode(side: Side) = when (side) {
            Side.LEFT -> 1
            Side.RIGHT -> 2
            Side.BOTH -> 4
        }

        fun gestureCode(gesture: Gesture) = when (gesture) {
            Gesture.DOUBLE_TAP -> 0x0201
            Gesture.TRIPLE_TAP -> 0x0301
            Gesture.HOLD -> 0x0401
        }

        fun actionCode(action: TouchAction) = when (action) {
            TouchAction.NONE -> 0x00
            TouchAction.PLAY_PAUSE -> 0x01
            TouchAction.ASSISTANT -> 0x04
            TouchAction.PREVIOUS -> 0x05
            TouchAction.NEXT -> 0x06
            TouchAction.NOISE_CONTROL -> 0x08
            TouchAction.VOLUME_UP -> 0x0b
            TouchAction.VOLUME_DOWN -> 0x0c
            TouchAction.GAME_MODE -> 0x11
        }
    }
}

private fun ByteArray.u8(i: Int) = if (i in indices) this[i].toInt() and 0xff else -1
private fun ByteArray.s8(i: Int) = if (i in indices) this[i].toInt() else 0
private fun ByteArray.u16(i: Int) = u8(i) or (u8(i + 1) shl 8)

class OppoCodec {
    private var pending = ByteArray(0)
    private var sequence = 0

    fun encode(id: Int, payload: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(PREAMBLE)
        var length = HEADER + payload.size
        while (length > 0x7f) {
            out.write(length and 0x7f or 0x80)
            length = length ushr 7
        }
        out.write(length)
        out.write(0)
        out.write(0)
        out.write(id and 0xff)
        out.write(id shr 8)
        out.write(sequence++ and 0xff)
        out.write(payload.size and 0xff)
        out.write(payload.size shr 8)
        out.write(payload)
        return out.toByteArray()
    }

    fun feed(bytes: ByteArray, length: Int): List<Frame> {
        pending += bytes.copyOf(length)
        val frames = mutableListOf<Frame>()
        var at = 0
        while (at < pending.size) {
            if (pending.u8(at) != PREAMBLE) { at++; continue }
            var size = 0
            var shift = 0
            var i = at + 1
            while (i < pending.size && pending.u8(i) and 0x80 != 0 && shift < 14) {
                size = size or ((pending.u8(i++) and 0x7f) shl shift)
                shift += 7
            }
            if (i >= pending.size) break
            size = size or ((pending.u8(i++) and 0x7f) shl shift)
            // Not a real frame start; resynchronise on the next preamble.
            if (size !in HEADER..MAX_FRAME) { at++; continue }
            if (pending.size - i < size) break
            val payloadSize = pending.u8(i + 5) or (pending.u8(i + 6) shl 8)
            // Some debug frames lie about their payload size; skip those whole.
            if (payloadSize == size - HEADER) {
                frames += Frame(
                    pending.u8(i + 2) or (pending.u8(i + 3) shl 8),
                    pending.copyOfRange(i + HEADER, i + size)
                )
            }
            at = i + size
        }
        pending = pending.copyOfRange(at, pending.size)
        return frames
    }

    private companion object {
        const val PREAMBLE = 0xaa
        const val HEADER = 7
        const val MAX_FRAME = 4096
    }
}
