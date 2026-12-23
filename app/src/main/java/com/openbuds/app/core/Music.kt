package com.openbuds.app.core

/** How LDAC spends its bandwidth: more is better sound, less is a steadier link. */
enum class LdacQuality(val kbps: Int?) { BEST(990), BALANCED(660), STEADY(330), ADAPTIVE(null) }

/** A Bluetooth codec both the phone and the buds can use, with the formats they share. */
data class Codec(val type: Int, val name: String, val rates: List<Int>, val bits: List<Int>) {
    val isLdac get() = type == LDAC

    companion object {
        const val SBC = 0
        const val AAC = 1
        const val APTX = 2
        const val APTX_HD = 3
        const val LDAC = 4
    }
}

data class CodecChoice(val type: Int, val rate: Int, val bits: Int, val ldac: LdacQuality? = null)

data class CodecState(val current: CodecChoice, val options: List<Codec>) {
    val codec get() = options.firstOrNull { it.type == current.type }
}

private fun rank(codec: Codec) = when {
    codec.isLdac -> 100
    "LHDC" in codec.name.uppercase() -> 90
    codec.type == Codec.APTX_HD -> 80
    codec.type == Codec.APTX -> 60
    codec.type == Codec.AAC -> 50
    codec.type == Codec.SBC -> 0
    else -> 70 // A phone maker's own codec, which is there because it beats the basic ones.
}

/** The best-sounding format for [codec]. */
fun Codec.best(ldac: LdacQuality = LdacQuality.BEST) = CodecChoice(
    type,
    // Streamed music is 44.1 or 48 kHz. Going higher would only spread the same bits thinner.
    rates.filter { it <= 48_000 }.maxOrNull() ?: rates.minOrNull() ?: 44_100,
    bits.maxOrNull() ?: 16,
    ldac.takeIf { isLdac },
)

/** The best of what's available, or null if there's nothing to choose from. */
fun List<Codec>.best(ldac: LdacQuality = LdacQuality.BEST) = maxByOrNull(::rank)?.best(ldac)

/**
 * The change worth making to reach the best codec, or null. Each change of format restarts the music
 * stream, so a codec that's already the best one keeps its sample rate and bit depth.
 */
fun CodecState.upgrade(ldac: LdacQuality): CodecChoice? {
    val best = options.best(ldac) ?: return null
    return if (best.type != current.type) best else current.copy(ldac = best.ldac).takeIf { it != current }
}

/**
 * Limits automatic codec changes. Some buds reconnect when their codec changes, and come back on the old
 * one; asking again every time they connect would then keep them reconnecting forever.
 */
class CodecAutomation {
    private var last: Pair<String, CodecChoice>? = null
    private var lastAt = 0L

    /** What to ask the buds at [address] for at [now] (ms), or null to leave them alone. */
    fun next(address: String, state: CodecState, ldac: LdacQuality, now: Long): CodecChoice? {
        val choice = state.upgrade(ldac) ?: return null
        if (last == address to choice && now - lastAt < AGAIN_MS) return null
        last = address to choice
        lastAt = now
        return choice
    }

    private companion object {
        const val AGAIN_MS = 10 * 60_000L
    }
}

/** What a music app has told us about the song it's playing. */
data class Song(val format: String?, val playing: Boolean, val hasOwnEq: Boolean)

/** Settings to put back when the music stops. Null means we left that one alone. */
data class Before(val gameMode: Boolean, val eq: Int?) {
    override fun toString() = "$gameMode,${eq ?: ""}"

    companion object {
        fun parse(text: String) = text.split(',').let { Before(it[0].toBoolean(), it.getOrNull(1)?.toIntOrNull()) }
    }
}

class MusicStep(val commands: List<BudsCommand>, val before: Before?)

/**
 * Gets the buds out of the music's way while a partner app plays: game mode costs quality, and a
 * second equaliser on top of the app's own spoils its correction. Everything is put back afterwards,
 * except what the user has changed in the meantime.
 */
fun musicStep(state: BudsState, flatEq: Int?, song: Song?, before: Before?): MusicStep {
    val playing = song?.playing == true
    val commands = mutableListOf<BudsCommand>()
    fun restoreEq(saved: Before) {
        if (saved.eq != null && state.eq == flatEq) commands += BudsCommand.SelectEq(saved.eq)
    }
    if (!playing) {
        if (before == null) return MusicStep(emptyList(), null)
        if (before.gameMode && state.toggles[Toggle.GAME_MODE] == false) commands += BudsCommand.SetToggle(Toggle.GAME_MODE, true)
        restoreEq(before)
        return MusicStep(commands, null)
    }
    var now = before ?: Before(state.toggles[Toggle.GAME_MODE] == true, null).also {
        if (it.gameMode) commands += BudsCommand.SetToggle(Toggle.GAME_MODE, false)
    }
    // Only when it's a fresh start or the app's equaliser was just turned on; later changes are the user's.
    val current = state.eq
    if (song!!.hasOwnEq && now.eq == null && flatEq != null && current != null && current != flatEq) {
        now = now.copy(eq = current)
        commands += BudsCommand.SelectEq(flatEq)
    } else if (!song.hasOwnEq && now.eq != null) {
        restoreEq(now)
        now = now.copy(eq = null)
    }
    return MusicStep(commands, now)
}
