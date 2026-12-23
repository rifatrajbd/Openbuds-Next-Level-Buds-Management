package com.openbuds.app.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeDown
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.*
import androidx.compose.ui.graphics.vector.ImageVector
import com.openbuds.app.core.*

val NoiseMode.label
    get() = when (this) {
        NoiseMode.OFF -> "Off"
        NoiseMode.TRANSPARENCY -> "Transparency"
        NoiseMode.ANC -> "Noise cancelling"
    }

/** Fits a third of the screen width. */
val NoiseMode.shortLabel get() = if (this == NoiseMode.ANC) "ANC" else label

val NoiseMode.icon: ImageVector
    get() = when (this) {
        NoiseMode.OFF -> Icons.Rounded.HearingDisabled
        NoiseMode.TRANSPARENCY -> Icons.Rounded.Hearing
        NoiseMode.ANC -> Icons.Rounded.NoiseAware
    }

val AncLevel.label
    get() = when (this) {
        AncLevel.LOW -> "Low"
        AncLevel.NORMAL -> "Medium"
        AncLevel.HIGH -> "High"
        AncLevel.DYNAMIC -> "Auto"
    }

val Toggle.label
    get() = when (this) {
        Toggle.HI_RES -> "Hi-Res audio"
        Toggle.SPATIAL -> "3D sound"
        Toggle.VOICE -> "Clearer voices"
        Toggle.GAME_MODE -> "Game mode"
        Toggle.WIND -> "Wind noise reduction"
        Toggle.WEAR -> "In-ear detection"
        Toggle.DUAL_DEVICE -> "Dual connection"
        Toggle.DYNAMIC_BASS -> "Dynamic bass"
        Toggle.GOLDEN_SOUND -> "Golden Sound"
        Toggle.EAR_ANC -> "Personalised noise cancelling"
    }

val Toggle.description
    get() = when (this) {
        Toggle.HI_RES -> "Higher-quality sound. The buds may reconnect."
        Toggle.SPATIAL -> "A wider, room-like sound"
        Toggle.VOICE -> "Brings speech forward"
        Toggle.GAME_MODE -> "Less delay between picture and sound"
        Toggle.WIND -> "Quieter wind when you're outdoors"
        Toggle.WEAR -> "Pause when you take a bud out"
        Toggle.DUAL_DEVICE -> "Stay connected to two devices at once"
        Toggle.DYNAMIC_BASS -> "Deeper bass that follows the music"
        Toggle.GOLDEN_SOUND -> "Sound tuned to your hearing"
        Toggle.EAR_ANC -> "Noise cancelling matched to your ears"
    }

val Toggle.icon: ImageVector
    get() = when (this) {
        Toggle.HI_RES -> Icons.Rounded.HighQuality
        Toggle.SPATIAL -> Icons.Rounded.SurroundSound
        Toggle.VOICE -> Icons.Rounded.RecordVoiceOver
        Toggle.GAME_MODE -> Icons.Rounded.SportsEsports
        Toggle.WIND -> Icons.Rounded.Air
        Toggle.WEAR -> Icons.Rounded.Hearing
        Toggle.DUAL_DEVICE -> Icons.Rounded.Devices
        Toggle.DYNAMIC_BASS -> Icons.Rounded.Speaker
        Toggle.GOLDEN_SOUND -> Icons.Rounded.GraphicEq
        Toggle.EAR_ANC -> Icons.Rounded.NoiseAware
    }

val Fit?.label
    get() = when (this) {
        Fit.GOOD -> "Good seal"
        Fit.FAIR -> "Could be better"
        Fit.POOR -> "Poor seal"
        Fit.UNKNOWN, null -> "No result"
    }

val Calibration.message
    get() = when (this) {
        Calibration.DONE -> "Noise cancelling is now matched to your ears."
        Calibration.TOO_QUIET -> "It's too quiet here. Try again with some steady background noise."
        Calibration.POOR_FIT -> "The buds aren't sealing well. Adjust them or try other ear tips."
        Calibration.WIND -> "There's too much wind. Try again indoors."
        Calibration.MOVEMENT -> "Keep your head still and try again."
        Calibration.AUDIO_PLAYING -> "Stop any music or calls and try again."
        Calibration.FAILED -> "The buds couldn't finish. Try again."
    }

val Interruption.message
    get() = when (this) {
        Interruption.AUDIO_PLAYING -> "Pause your music and try again."
        Interruption.BUD_REMOVED -> "A bud came out. Put both back in and try again."
        Interruption.FAILED -> "The buds couldn't continue. Try again."
    }

val EarState.label
    get() = when (this) {
        EarState.IN_CASE -> "In case"
        EarState.OUT_OF_EAR -> "Not worn"
        EarState.IN_EAR -> "In ear"
    }

val Side.label
    get() = when (this) {
        Side.LEFT -> "Left bud"
        Side.RIGHT -> "Right bud"
        Side.BOTH -> "Both buds"
    }

val Gesture.label
    get() = when (this) {
        Gesture.DOUBLE_TAP -> "Double tap"
        Gesture.TRIPLE_TAP -> "Triple tap"
        Gesture.HOLD -> "Touch and hold"
    }

val TouchAction.label
    get() = when (this) {
        TouchAction.NONE -> "Nothing"
        TouchAction.PLAY_PAUSE -> "Play or pause"
        TouchAction.PREVIOUS -> "Previous track"
        TouchAction.NEXT -> "Next track"
        TouchAction.VOLUME_UP -> "Volume up"
        TouchAction.VOLUME_DOWN -> "Volume down"
        TouchAction.ASSISTANT -> "Voice assistant"
        TouchAction.GAME_MODE -> "Game mode"
        TouchAction.NOISE_CONTROL -> "Noise control"
    }

val TouchAction.icon: ImageVector
    get() = when (this) {
        TouchAction.NONE -> Icons.Rounded.Block
        TouchAction.PLAY_PAUSE -> Icons.Rounded.PlayArrow
        TouchAction.PREVIOUS -> Icons.Rounded.SkipPrevious
        TouchAction.NEXT -> Icons.Rounded.SkipNext
        TouchAction.VOLUME_UP -> Icons.AutoMirrored.Rounded.VolumeUp
        TouchAction.VOLUME_DOWN -> Icons.AutoMirrored.Rounded.VolumeDown
        TouchAction.ASSISTANT -> Icons.Rounded.Mic
        TouchAction.GAME_MODE -> Icons.Rounded.SportsEsports
        TouchAction.NOISE_CONTROL -> Icons.Rounded.NoiseAware
    }
