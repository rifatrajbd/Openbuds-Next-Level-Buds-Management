package com.openbuds.app.core

enum class Side { LEFT, RIGHT, BOTH }

data class Battery(val level: Int, val charging: Boolean)

enum class EarState { IN_CASE, OUT_OF_EAR, IN_EAR }

enum class NoiseMode { OFF, TRANSPARENCY, ANC }

enum class AncLevel { LOW, NORMAL, HIGH, DYNAMIC }

enum class Toggle {
    HI_RES, SPATIAL, VOICE, GAME_MODE, WIND, WEAR, DUAL_DEVICE, DYNAMIC_BASS, GOLDEN_SOUND, EAR_ANC
}

/** Things the buds can do that have no on/off state to report. */
enum class Ability { FIND, FIT_TEST, HEARING_TEST, EAR_CALIBRATION }

enum class Gesture { DOUBLE_TAP, TRIPLE_TAP, HOLD }

enum class TouchAction {
    NONE, PLAY_PAUSE, PREVIOUS, NEXT, VOLUME_UP, VOLUME_DOWN, ASSISTANT, GAME_MODE, NOISE_CONTROL
}

data class TouchSlot(val side: Side, val gesture: Gesture)

data class EqBand(val frequency: Int, val gain: Int)

/** An equaliser curve stored on the buds. [id] is 0 until the buds assign one. */
data class CustomEq(val id: Int, val name: String, val min: Int, val max: Int, val bands: List<EqBand>)

/** [band] is 0 when the buds have a single bass control, otherwise 1 low, 2 mid, 3 high. */
data class BassBand(val band: Int, val min: Int, val max: Int, val level: Int)

data class HostDevice(val address: String, val name: String, val connected: Boolean, val isThisPhone: Boolean)

enum class HostAction { DISCONNECT, CONNECT, FORGET }

/**
 * What the buds have told us so far. A null or missing entry means "not reported",
 * and the UI hides the matching control, so unsupported features never show up.
 */
data class BudsState(
    val left: Battery? = null,
    val right: Battery? = null,
    val case: Battery? = null,
    val leftEar: EarState? = null,
    val rightEar: EarState? = null,
    val noiseMode: NoiseMode? = null,
    val ancLevel: AncLevel? = null,
    val ancLevels: List<AncLevel> = emptyList(),
    val toggles: Map<Toggle, Boolean> = emptyMap(),
    val abilities: Set<Ability> = emptySet(),
    val eq: Int? = null,
    val customEqs: List<CustomEq>? = null,
    val bass: List<BassBand> = emptyList(),
    val hosts: List<HostDevice> = emptyList(),
    val touch: Map<TouchSlot, TouchAction> = emptyMap(),
    val firmware: String? = null,
) {
    val hasBattery get() = left != null || right != null || case != null
}

sealed interface BudsCommand {
    data class SetNoise(val mode: NoiseMode, val level: AncLevel? = null) : BudsCommand
    data class SetToggle(val toggle: Toggle, val on: Boolean) : BudsCommand
    data class SetTouch(val slot: TouchSlot, val action: TouchAction) : BudsCommand
    data class SelectEq(val id: Int) : BudsCommand
    /** Creates the curve if its id is 0, otherwise saves and selects it. */
    data class SaveEq(val eq: CustomEq) : BudsCommand
    data class DeleteEq(val eq: CustomEq) : BudsCommand
    data class SetBass(val band: BassBand) : BudsCommand
    data class ManageHost(val address: String, val action: HostAction) : BudsCommand
    data class FindBuds(val ring: Boolean) : BudsCommand
    data class FitTest(val on: Boolean) : BudsCommand
    data class CalibrateAnc(val on: Boolean) : BudsCommand
    data class HearingTest(val on: Boolean) : BudsCommand
    /** Plays test tone 1 to 6 in one ear at [level], one of [HearingLevels.stops]. */
    data class PlayTone(val side: Side, val tone: Int, val level: Int) : BudsCommand
    /** Stores a hearing profile, left ear's six levels then the right's, and turns it on. */
    data class SaveHearing(val id: Int, val name: String, val levels: List<Int>) : BudsCommand
}

object HearingLevels {
    val stops = listOf(
        -120, -88, -55, -52, -49, -45, -41, -38, -35, -30, -25, -22, -19, -15, -11, -8, -5, -1, 3, 5, 7, 10, 13, 15, 17
    )
    const val START = 9
    /** From here up the tones are loud for someone with normal hearing. */
    const val LOUD = 21
    private val storable = listOf(-55, -49, -41, -35, -25, -19, -11, -5, 3, 7, 13, 17)

    /** Buds only store certain levels. */
    fun nearest(level: Int) = storable.minBy { kotlin.math.abs(it - level) }
}

enum class Fit { GOOD, FAIR, POOR, UNKNOWN }

enum class Calibration { DONE, TOO_QUIET, POOR_FIT, WIND, MOVEMENT, AUDIO_PLAYING, FAILED }

enum class Interruption { AUDIO_PLAYING, BUD_REMOVED, FAILED }

/** One-off news from the buds, as opposed to lasting state. */
sealed interface BudsEvent {
    data class FitResult(val left: Fit?, val right: Fit?) : BudsEvent
    data class CalibrationResult(val result: Calibration) : BudsEvent
    data class HearingInterrupted(val reason: Interruption) : BudsEvent
    data class Refused(val command: BudsCommand, val message: String) : BudsEvent
}

/** Whether sending [older] first would make no difference. */
fun BudsCommand.replaces(older: BudsCommand) = when (this) {
    is BudsCommand.SetNoise -> older is BudsCommand.SetNoise && (level != null || older.level == null)
    is BudsCommand.SetToggle -> older is BudsCommand.SetToggle && older.toggle == toggle
    is BudsCommand.SetTouch -> older is BudsCommand.SetTouch && older.slot == slot
    is BudsCommand.SelectEq -> older is BudsCommand.SelectEq
    is BudsCommand.SetBass -> older is BudsCommand.SetBass && older.band.band == band.band
    else -> false
}

/** The state we expect once [command] is accepted, shown until the buds confirm it. */
fun BudsState.expecting(command: BudsCommand): BudsState = when (command) {
    is BudsCommand.SetNoise -> copy(noiseMode = command.mode, ancLevel = command.level ?: ancLevel)
    is BudsCommand.SetToggle -> copy(toggles = toggles + (command.toggle to command.on))
    is BudsCommand.SetTouch -> copy(touch = touch + (command.slot to command.action))
    is BudsCommand.SelectEq -> copy(eq = command.id)
    is BudsCommand.SaveEq ->
        if (command.eq.id == 0) this
        else copy(eq = command.eq.id, customEqs = customEqs?.map { if (it.id == command.eq.id) command.eq else it })
    is BudsCommand.SetBass -> copy(bass = bass.map { if (it.band == command.band.band) command.band else it })
    else -> this
}
