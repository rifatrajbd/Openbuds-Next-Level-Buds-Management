package com.openbuds.app

import com.openbuds.app.core.*
import com.openbuds.app.core.BudsCommand.SelectEq
import com.openbuds.app.core.BudsCommand.SetToggle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MusicTest {
    private val sbc = Codec(Codec.SBC, "SBC", listOf(44_100, 48_000), listOf(16))
    private val aac = Codec(Codec.AAC, "AAC", listOf(44_100), listOf(16))
    private val ldac = Codec(Codec.LDAC, "LDAC", listOf(44_100, 48_000, 96_000), listOf(16, 24, 32))
    private val lhdc = Codec(9, "LHDC V5", listOf(48_000, 96_000), listOf(16, 24))

    @Test fun picksTheBestSharedCodec() {
        assertEquals(CodecChoice(Codec.LDAC, 48_000, 32, LdacQuality.BEST), listOf(sbc, aac, ldac).best())
        assertEquals(LdacQuality.BALANCED, listOf(sbc, ldac).best(LdacQuality.BALANCED)!!.ldac)
        assertEquals(CodecChoice(9, 48_000, 24), listOf(sbc, lhdc, aac).best())
        assertEquals(CodecChoice(Codec.AAC, 44_100, 16), listOf(sbc, aac).best())
        assertNull(emptyList<Codec>().best())
    }

    private val onAac = CodecState(CodecChoice(Codec.AAC, 44_100, 16), listOf(sbc, aac, ldac))

    @Test fun doesNotKeepSwitchingBudsThatReconnect() {
        val automation = CodecAutomation()
        // The buds drop the link on every change and come back on AAC a few seconds later.
        val asked = (0L..60_000L step 5_000).mapNotNull { automation.next("A", onAac, LdacQuality.ADAPTIVE, it) }
        assertEquals(listOf(CodecChoice(Codec.LDAC, 48_000, 32, LdacQuality.ADAPTIVE)), asked)
        assertEquals(asked[0], automation.next("B", onAac, LdacQuality.ADAPTIVE, 61_000))
        assertEquals(asked[0], automation.next("A", onAac, LdacQuality.ADAPTIVE, 3_600_000))
    }

    @Test fun leavesTheFormatOfTheBestCodecAlone() {
        val current = CodecChoice(Codec.LDAC, 96_000, 24, LdacQuality.ADAPTIVE)
        val state = CodecState(current, listOf(sbc, aac, ldac))
        assertNull(state.upgrade(LdacQuality.ADAPTIVE))
        assertEquals(current.copy(ldac = LdacQuality.BALANCED), state.upgrade(LdacQuality.BALANCED))
    }

    private val buds = BudsState(eq = 2, toggles = mapOf(Toggle.GAME_MODE to true))
    private val song = Song("FLAC", playing = true, hasOwnEq = true)

    /** Applies the commands as the buds would. */
    private fun BudsState.after(step: MusicStep) = step.commands.fold(this) { state, command -> state.expecting(command) }

    @Test fun stepsAsideForTheMusicAndPutsEverythingBack() {
        val start = musicStep(buds, 0, song, null)
        assertEquals(listOf(SetToggle(Toggle.GAME_MODE, false), SelectEq(0)), start.commands)
        val during = buds.after(start)
        assertEquals(emptyList<BudsCommand>(), musicStep(during, 0, song, start.before).commands)
        val end = musicStep(during, 0, null, Before.parse(start.before.toString()))
        assertEquals(buds, during.after(end))
        assertNull(end.before)
    }

    @Test fun keepsWhatTheUserChangedMeanwhile() {
        val start = musicStep(buds, 0, song, null)
        val during = buds.after(start).copy(eq = 3)
        assertEquals(emptyList<BudsCommand>(), musicStep(during, 0, song, start.before).commands)
        assertEquals(listOf(SetToggle(Toggle.GAME_MODE, true)), musicStep(during, 0, null, start.before).commands)
    }

    @Test fun followsTheAppsEqualiser() {
        val plain = song.copy(hasOwnEq = false)
        val start = musicStep(buds, 0, plain, null)
        assertEquals(listOf(SetToggle(Toggle.GAME_MODE, false)), start.commands)
        val on = musicStep(buds.after(start), 0, song, start.before)
        assertEquals(listOf(SelectEq(0)), on.commands)
        val off = musicStep(buds.after(start).after(on), 0, plain, on.before)
        assertEquals(listOf(SelectEq(2)), off.commands)
    }

    @Test fun leavesBudsWithoutPresetsOrGameModeAlone() {
        val step = musicStep(BudsState(), null, song, null)
        assertEquals(emptyList<BudsCommand>(), step.commands)
        assertEquals(emptyList<BudsCommand>(), musicStep(BudsState(), null, null, step.before).commands)
    }
}
