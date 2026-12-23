package com.openbuds.app.core

import com.openbuds.app.core.oppo.OppoProtocol

class BudsModel(
    val name: String,
    /** False for buds matched only by brand, whose features are discovered by asking. */
    val known: Boolean,
    /** Built-in equaliser presets by id. Empty when we don't know what the ids mean. */
    val eqPresets: List<String>,
    val touchActions: List<TouchAction>,
    val protocol: () -> BudsProtocol,
) {
    fun actionsFor(slot: TouchSlot): List<TouchAction> =
        if (slot.side == Side.BOTH) listOf(TouchAction.NONE, TouchAction.GAME_MODE) else touchActions

    /** A reason the change would be refused right now, or null if it can be sent. */
    fun blockedReason(command: BudsCommand, state: BudsState): String? {
        val ears = listOfNotNull(state.leftEar, state.rightEar)
        // Some models have no wear sensor and never report "in ear".
        if (ears.size < 2) return null
        val worn = ears.count { it == EarState.IN_EAR }
        return when (command) {
            is BudsCommand.SetNoise -> when {
                ears.all { it == EarState.IN_CASE } -> "Put your buds in first"
                command.mode == NoiseMode.ANC && worn == 1 && state.ancLevels.isNotEmpty() ->
                    "Put both buds in to use noise cancelling"
                else -> null
            }
            BudsCommand.FitTest(true), BudsCommand.CalibrateAnc(true), BudsCommand.HearingTest(true) ->
                if (worn < 2) "Put both buds in first" else null
            else -> null
        }
    }
}

object Catalog {
    private val realmeEq = listOf("Balanced", "Bass boost", "Clear vocals", "Clear bass")
    private val basicTouch = TouchAction.entries - TouchAction.GAME_MODE - TouchAction.NOISE_CONTROL
    private val fullTouch = TouchAction.entries.toList()

    private val fourLevels = AncLevel.entries.toList()
    private val threeLevels = fourLevels - AncLevel.DYNAMIC

    private fun realme(name: String, levels: List<AncLevel>?, eq: List<String> = realmeEq, known: Boolean = true) =
        BudsModel(name, known, eq, if (levels == null) basicTouch else fullTouch) { OppoProtocol(levels.orEmpty()) }

    private val models: List<BudsModel> =
        listOf(
            "Air8 Pro", "Air8", "Air7 Pro", "Air7", "Air6 Pro", "Air6", "Air 5 Pro", "Air 5",
            "T500 Pro", "N1 Pro", "Wireless 6 ANC", "Wireless 5 ANC",
        ).map { realme("realme Buds $it", fourLevels) } +
            listOf("T310", "N1").map { realme("realme Buds $it", threeLevels) } +
            listOf("T500", "T300", "T200", "T200x", "Wireless 3").map { realme("realme Buds $it", emptyList()) } +
            listOf("T200 Lite", "Clip", "Air 3S", "Wireless 6", "Wireless 6 Neo", "Wireless 3 Neo")
                .map { realme("realme Buds $it", null) } +
            listOf("T110", "T100", "T01").map { realme("realme Buds $it", null, eq = emptyList()) }

    private fun key(name: String) = name.lowercase().filter(Char::isLetterOrDigit)

    /** The model for a Bluetooth name, or null when it isn't a supported brand of buds. */
    fun match(name: String): BudsModel? {
        val key = key(name)
        return models.firstOrNull { key(it.name) == key }
            ?: if (key.startsWith("realme") && "buds" in key) genericRealme(name) else null
    }

    fun genericRealme(name: String) = realme(name, emptyList(), known = false)
}
