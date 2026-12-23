package com.openbuds.app

import com.openbuds.app.core.*
import com.openbuds.app.core.oppo.OppoCodec
import com.openbuds.app.core.oppo.OppoProtocol
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test

/** Hex strings marked "captured" are traffic from real buds. */
class ProtocolTest {
    private fun hex(s: String) = s.chunked(2).map { it.toInt(16).toByte() }.toByteArray()

    private fun decode(id: Int, payload: String, start: BudsState = BudsState(), levels: Boolean = true) =
        OppoProtocol(if (levels) AncLevel.entries.toList() else emptyList()).decode(start, Frame(id, hex(payload)))

    private val captured = hex(
        "AA4100000881013A00000E010100000101010101010205010103000101040C0101050001010600020100000201010102010206020103000201040B0201050002010600" +
            "AA0F000006810208000003016402640346"
    )

    @Test fun encodesFrame() {
        assertArrayEquals(hex("AA0A00000404000300010110"), OppoCodec().encode(0x0404, hex("010110")))
        val long = OppoCodec().encode(0x0106, ByteArray(200))
        assertEquals(200, OppoCodec().feed(long, long.size).single().payload.size)
    }

    @Test fun decodesCapturedStreamHoweverItIsSplit() {
        for (size in listOf(1, 5, 64, captured.size)) {
            val protocol = OppoProtocol(emptyList())
            var state = BudsState()
            captured.toList().chunked(size).forEach { part ->
                protocol.feed(part.toByteArray(), part.size).forEach { state = protocol.decode(state, it).state }
            }
            assertEquals(Battery(100, false), state.left)
            assertEquals(Battery(70, false), state.case)
            assertEquals(TouchAction.PREVIOUS, state.touch[TouchSlot(Side.LEFT, Gesture.DOUBLE_TAP)])
            assertEquals(TouchAction.VOLUME_UP, state.touch[TouchSlot(Side.RIGHT, Gesture.HOLD)])
        }
    }

    @Test fun resynchronisesAfterGarbageAndBadFrames() {
        // Garbage, then a well-framed packet whose payload size is wrong.
        val noise = hex("0102AA03" + "AA0800000402010500FF")
        val bytes = noise + captured
        assertEquals(listOf(0x8108, 0x8106), OppoCodec().feed(bytes, bytes.size).map { it.id })
    }

    @Test fun decodesBattery() {
        val state = decode(0x8106, "0003" + "01D0" + "0232" + "0300").state
        assertEquals(Battery(80, true), state.left)
        assertEquals(Battery(50, false), state.right)
        assertNull(state.case)
    }

    @Test fun decodesNoiseControl() {
        assertEquals(AncLevel.DYNAMIC, decode(0x810c, "00010120").state.ancLevel)
        assertEquals(NoiseMode.TRANSPARENCY, decode(0x0204, "03010102").state.noiseMode)
        assertTrue(decode(0x810c, "00010108", levels = false).state.ancLevels.isEmpty())
        assertEquals(4, decode(0x810c, "00010104", levels = false).state.ancLevels.size)
    }

    @Test fun decodesSwitches() = assertEquals(
        mapOf(Toggle.HI_RES to false, Toggle.GAME_MODE to true),
        decode(0x810d, "000218000601").state.toggles
    )

    @Test fun decodesFirmware() {
        assertEquals("1.1.0.75", decode(0x8105, "0003312c322c312e312e302e37352c322c322c312e312e302e37352c332c322c303031").state.firmware)
        assertEquals("142.142.129", decode(0x8105, "0009312C312C302C312C322C3134322C312C342C302C322C312C382C322C322C3134322C322C342C302C332C312C33332C332C322C3132392C332C342C30").state.firmware)
    }

    @Test fun refusalAndTruncationAreHarmless() {
        assertEquals(1, decode(0x810c, "01").status)
        for (id in listOf(0x8105, 0x8106, 0x8108, 0x8109, 0x810c, 0x810d, 0x810f, 0x8112, 0x8122, 0x8124, 0x812c, 0x8100, 0x8200, 0x0503, 0x0504, 0x0506, 0x0508, 0x0204))
            for (payload in listOf("", "00", "0001", "000101", "0301", "0503", "0002", "0001FA0604", "0001FA060403", "04", "0401", "08", "0B", "0602AABB")) decode(id, payload)
    }

    @Test fun matchesModels() {
        assertEquals("realme Buds Air6 Pro", Catalog.match("realme Buds Air6 Pro")!!.name)
        assertEquals("realme Buds Air6", Catalog.match("Realme Buds Air 6")!!.name)
        assertTrue(Catalog.match("realme Buds Air7 Pro")!!.known)
        assertFalse(Catalog.match("realme Buds Air9")!!.known)
        assertFalse(Catalog.match("realme TechLife Buds T100X")!!.known)
        assertNull(Catalog.match("realme Watch 5"))
        assertNull(Catalog.match("WH-1000XM5"))
    }

    @Test fun ancNeedsBudsWorn() {
        val model = Catalog.match("realme Buds Air6 Pro")!!
        val one = BudsState(leftEar = EarState.IN_EAR, rightEar = EarState.IN_CASE, ancLevels = AncLevel.entries.toList())
        assertNotNull(model.blockedReason(BudsCommand.SetNoise(NoiseMode.ANC), one))
        assertNull(model.blockedReason(BudsCommand.SetNoise(NoiseMode.TRANSPARENCY), one))
    }

    private fun session(buds: FakeBuds, levels: Boolean = true, block: suspend (BudsSession) -> Unit) = runBlocking {
        val session = BudsSession(buds.input, buds.output, OppoProtocol(if (levels) AncLevel.entries.toList() else emptyList()), replyTimeoutMs = 100)
        val reader = launch { session.readLoop() }
        try { block(session) } finally { buds.close(); reader.join() }
    }

    @Test fun fullConversation() = session(FakeBuds()) { s ->
        assertTrue(s.handshake())
        assertEquals(6, s.state.value.touch.size)
        assertEquals(6, s.state.value.toggles.size)
        assertEquals(Ability.entries.toSet(), s.state.value.abilities)
        assertEquals(listOf(BassBand(0, -5, 5, 3)), s.state.value.bass)
        assertEquals("1.1.0.75", s.state.value.firmware)

        assertEquals(0, s.send(BudsCommand.SetNoise(NoiseMode.ANC, AncLevel.LOW)))
        assertEquals(AncLevel.LOW, s.state.value.ancLevel)
        assertEquals(0, s.send(BudsCommand.SetNoise(NoiseMode.OFF)))
        assertEquals(NoiseMode.OFF, s.state.value.noiseMode)
        assertEquals(0, s.send(BudsCommand.SetToggle(Toggle.GAME_MODE, true)))
        assertEquals(true, s.state.value.toggles[Toggle.GAME_MODE])
        val slot = TouchSlot(Side.RIGHT, Gesture.HOLD)
        assertEquals(0, s.send(BudsCommand.SetTouch(slot, TouchAction.ASSISTANT)))
        assertEquals(TouchAction.ASSISTANT, s.state.value.touch[slot])
    }

    @Test fun unsupportedFeaturesStayHidden() {
        val buds = FakeBuds(silent = setOf(OppoProtocol.ANC_GET, OppoProtocol.SWITCH_GET))
        session(buds, levels = false) { s ->
            assertTrue(s.handshake())
            assertNull(s.state.value.noiseMode)
            assertTrue(s.state.value.toggles.isEmpty())
            assertNotNull(s.state.value.firmware)
        }
    }

    @Test fun otherServicesAreRejected() =
        session(FakeBuds(silent = setOf(OppoProtocol.BATTERY))) { assertFalse(it.handshake()) }

    @Test fun ignoredChangeIsRolledBack() =
        session(FakeBuds(silent = setOf(OppoProtocol.SWITCH_SET))) { s ->
            s.handshake()
            assertNull(s.send(BudsCommand.SetToggle(Toggle.GAME_MODE, true)))
            assertEquals(false, s.state.value.toggles[Toggle.GAME_MODE])
        }

    @Test fun quickTapsShowAtOnceAndOnlyTheLastIsSent() {
        val buds = FakeBuds()
        session(buds) { s ->
            s.handshake()
            coroutineScope {
                val taps = listOf(true, false, true, false, true).map { on ->
                    async(start = CoroutineStart.UNDISPATCHED) { s.send(BudsCommand.SetToggle(Toggle.GAME_MODE, on)) }
                        .also { assertEquals(on, s.state.value.toggles[Toggle.GAME_MODE]) }
                }
                assertEquals(List(5) { 0 }, taps.awaitAll())
            }
            assertEquals(true, s.state.value.toggles[Toggle.GAME_MODE])
            // The first was already on its way; the three in the middle were overtaken.
            assertEquals(2, buds.received.count { it.first == OppoProtocol.SWITCH_SET })
        }
    }

    @Test fun laterTapsReplaceEarlierOnes() {
        val anc = BudsCommand.SetNoise(NoiseMode.ANC)
        assertTrue(BudsCommand.SetNoise(NoiseMode.OFF).replaces(anc))
        assertFalse(anc.replaces(BudsCommand.SetNoise(NoiseMode.ANC, AncLevel.LOW)))
        assertFalse(BudsCommand.SetToggle(Toggle.GAME_MODE, true).replaces(BudsCommand.SetToggle(Toggle.GOLDEN_SOUND, true)))
        assertFalse(BudsCommand.FindBuds(false).replaces(BudsCommand.FindBuds(true)))
    }

    @Test fun liveUpdatesArrive() {
        val buds = FakeBuds()
        session(buds) { s ->
            s.handshake()
            buds.event(1, 2, 1, 42, 2, 41)
            withTimeout(2000) { while (s.state.value.left?.level != 42) delay(5) }
            assertNull(s.state.value.case)
        }
    }

    @Test fun decodesCapturedBassBands() = assertEquals(
        listOf(BassBand(1, -5, 5, 3), BassBand(2, -5, 5, -3), BassBand(3, -5, 5, 2)),
        decode(0x812c, "0003FB050301FB05FD02FB050203").state.bass
    )

    @Test fun decodesHosts() = assertEquals(
        // Address as captured (reversed), then length, connected, this phone, name.
        listOf(HostDevice("70:4D:E7:B1:1C:64", "Pixel", true, true)),
        decode(0x8112, "0001" + "641CB1E74D70" + "08" + "02" + "01" + "05" + "506978656C").state.hosts
    )

    @Test fun decodesTestResults() {
        val protocol = OppoProtocol(emptyList())
        fun event(payload: String) = protocol.decode(BudsState(), Frame(0x0204, hex(payload))).event
        assertEquals(BudsEvent.FitResult(Fit.GOOD, Fit.GOOD), event("0401010201")) // captured
        assertEquals(BudsEvent.FitResult(Fit.POOR, null), event("040106"))
        assertEquals(BudsEvent.CalibrationResult(Calibration.POOR_FIT), event("0B02"))
        assertEquals(BudsEvent.HearingInterrupted(Interruption.BUD_REMOVED), event("080205"))
        assertNull(event("080206"))
    }

    @Test fun decodesPushedSwitches() =
        assertEquals(mapOf(Toggle.SPATIAL to true, Toggle.DYNAMIC_BASS to false), decode(0x0503, "021B011D00").state.toggles)

    @Test fun equaliserAndBass() = session(FakeBuds()) { s ->
        s.handshake()
        assertEquals(0, s.send(BudsCommand.SelectEq(2)))
        assertEquals(2, s.state.value.eq)
        assertEquals(0, s.send(BudsCommand.SetBass(BassBand(0, -5, 5, -4))))
        assertEquals(-4, s.state.value.bass.single().level)

        val bands = listOf(62, 250, 1000, 4000, 8000, 16000).map { EqBand(it, 0) }
        assertEquals(0, s.send(BudsCommand.SaveEq(CustomEq(0, "Custom 1", -6, 6, bands))))
        val made = s.state.value.customEqs!!.single()
        assertEquals("Custom 1", made.name)
        assertEquals(made.id, s.state.value.eq)
        val edited = made.copy(bands = bands.map { it.copy(gain = -6) })
        assertEquals(0, s.send(BudsCommand.SaveEq(edited)))
        assertEquals(edited, s.state.value.customEqs!!.single())
        assertEquals(0, s.send(BudsCommand.DeleteEq(edited)))
        assertEquals(emptyList<CustomEq>(), s.state.value.customEqs)
        assertEquals(0, s.state.value.eq)
    }

    @Test fun hearingProfileMatchesTheDocumentedBytes() {
        val buds = FakeBuds()
        session(buds) { s ->
            s.handshake()
            assertEquals(0, s.send(BudsCommand.HearingTest(true)))
            assertEquals(0, s.send(BudsCommand.PlayTone(Side.RIGHT, 6, -30)))
            assertEquals(0, s.send(BudsCommand.HearingTest(false)))
            assertEquals(0, s.send(BudsCommand.SaveHearing(0x01020304, "2026", List(12) { HearingLevels.nearest(-30) })))
            assertEquals(true, s.state.value.toggles[Toggle.GOLDEN_SOUND])
        }
        val sent = buds.received.filter { it.first in listOf(0x040d, 0x040e) }.map { it.second }
        assertEquals(listOf(2, 1), sent[0])
        assertEquals(listOf(4), sent[1])
        assertEquals(listOf(3, 1, 2, 6, 0xe2), sent[2])
        assertEquals(listOf(listOf(4), listOf(2, 0)), sent.subList(3, 5))
        assertEquals(listOf(3, 12, 1, 1), sent[5].take(4))
        assertEquals(listOf(1, 2, 3, 4) + "2026".map { it.code }, sent[5].drop(38))
    }

    @Test fun asksOnlyWhatTheBudsSupport() {
        val buds = FakeBuds(capabilities = listOf(1))
        session(buds) { s ->
            s.handshake()
            assertTrue(s.state.value.abilities.isEmpty())
            assertNull(s.state.value.customEqs)
        }
        assertTrue(buds.received.none { it.first in listOf(OppoProtocol.EQ_GET, OppoProtocol.BASS_GET) })
    }

    @Test fun connectingChangesNothing() {
        val buds = FakeBuds()
        session(buds) { it.handshake() }
        assertTrue(buds.received.all { it.first < 0x0400 })
    }
}
