package com.openbuds.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.openbuds.app.bt.CodecAccess
import com.openbuds.app.core.*

fun rateLabel(hz: Int) = if (hz % 1000 == 0) "${hz / 1000} kHz" else "${hz / 100 / 10f} kHz"

val LdacQuality.label
    get() = when (this) {
        LdacQuality.BEST -> "Best"
        LdacQuality.BALANCED -> "Balanced"
        LdacQuality.STEADY -> "Steady"
        LdacQuality.ADAPTIVE -> "Adaptive"
    }

private val LdacQuality.explanation
    get() = when (this) {
        LdacQuality.BEST -> "990 kbps. The most detail. If the music skips in busy places, choose Balanced."
        LdacQuality.BALANCED -> "660 kbps. Very good sound that copes better with crowded places."
        LdacQuality.STEADY -> "330 kbps. The steadiest connection, with the least detail."
        LdacQuality.ADAPTIVE -> "The phone lowers and raises quality as the connection changes."
    }

fun codecSummary(state: CodecState) = listOfNotNull(
    rateLabel(state.current.rate), "${state.current.bits}-bit", state.current.ldac?.let { q -> q.kbps?.let { "$it kbps" } ?: "adaptive" },
).joinToString("  ·  ")

/** What the user can do about the codec and the partner app. */
class MusicActions(
    val onApprove: () -> Unit,
    val onDeveloperOptions: () -> Unit,
    val onAuto: (Boolean) -> Unit,
    val onLdac: (LdacQuality) -> Unit,
    val onCodec: (CodecChoice) -> Unit,
    val onTuned: (Boolean) -> Unit,
    val onOpenTuned: () -> Unit,
)

@Composable
fun MusicScreen(
    access: CodecAccess, auto: Boolean, ldac: LdacQuality,
    state: BudsState, song: Song?, tuned: Boolean, tunedInstalled: Boolean,
    actions: MusicActions, onCommand: (BudsCommand) -> Unit, onBack: () -> Unit,
) = Page("Music quality", onBack) {
    when (access) {
        is CodecAccess.Ready -> CodecControls(access.state, auto, ldac, actions)
        CodecAccess.NeedsApproval -> Guide(
            Icons.Rounded.HighQuality, "Unlock better sound",
            "Your phone picks how music travels to your buds, and it often plays safe. " +
                "Link your buds to OpenBuds and it can choose the best quality for you.",
        ) { Button(actions.onApprove) { Text("Link my buds") } }
        else -> {
            Explanation(
                if (access == CodecAccess.TooOld) "Apps can choose the Bluetooth codec from Android 13. On this phone you can set it yourself in Developer options."
                else "This phone isn't letting apps see the Bluetooth codec right now. You can check it in Developer options, under Bluetooth audio codec."
            )
            FilledTonalButton(actions.onDeveloperOptions, Modifier.padding(horizontal = 16.dp)) { Text("Open Developer options") }
        }
    }

    state.toggles[Toggle.HI_RES]?.let { on ->
        SectionTitle("On the buds")
        RowGroup(listOf {
            SwitchRow(Toggle.HI_RES.label, "Lets the buds use their best codec. They may reconnect.", Toggle.HI_RES.icon, on) {
                onCommand(BudsCommand.SetToggle(Toggle.HI_RES, it))
            }
        })
    }

    SectionTitle("Tuned Music")
    RowGroup(buildList {
        add {
            SwitchRow(
                "Work with Tuned", "While Tuned plays, game mode is off, and the buds' equaliser steps aside if Tuned is correcting " +
                    "the sound. Your settings come back afterwards.",
                Icons.Rounded.MusicNote, tuned, actions.onTuned,
            )
        }
        if (tuned && song != null) add {
            Row("Playing from Tuned", detail = song.format, icon = Icons.Rounded.GraphicEq)
        }
        add {
            Row(if (tunedInstalled) "Open Tuned" else "Get Tuned", Modifier.clickable(onClick = actions.onOpenTuned), icon = Icons.Rounded.LibraryMusic) {
                Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null)
            }
        }
    })
}

@Composable
private fun CodecControls(state: CodecState, auto: Boolean, ldac: LdacQuality, actions: MusicActions) {
    val colors = MaterialTheme.colorScheme
    Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(28.dp), color = colors.secondaryContainer) {
        Column(Modifier.padding(24.dp)) {
            Text("Playing over", style = MaterialTheme.typography.labelLarge)
            Text(state.codec?.name ?: "Unknown codec", style = MaterialTheme.typography.displaySmall)
            Text(codecSummary(state), style = MaterialTheme.typography.bodyLarge)
        }
    }
    Spacer(Modifier.height(16.dp))
    MainSwitch("Best quality automatically", auto, actions.onAuto)
    Explanation("Each time your buds connect, OpenBuds switches them to the best codec that your phone and buds share. The music pauses for a moment when the codec changes.")

    val codec = state.codec
    if (codec?.isLdac == true) {
        SectionTitle("LDAC quality")
        val shown = if (auto) ldac else state.current.ldac
        PillSelector(LdacQuality.entries, shown, {
            if (auto) actions.onLdac(it) else actions.onCodec(state.current.copy(ldac = it))
        }, Modifier.height(48.dp)) { Text(it.label, style = MaterialTheme.typography.labelLarge, maxLines = 1) }
        shown?.let { Explanation(it.explanation) }
    }
    if (auto) return

    SectionTitle("Codec")
    RowGroup(state.options.map { option ->
        {
            val selected = option.type == state.current.type
            Row(
                option.name, Modifier.selectable(selected, role = Role.RadioButton) { if (!selected) actions.onCodec(option.best(ldac)) },
                detail = "Up to ${rateLabel(option.rates.maxOrNull() ?: 0)}, ${option.bits.maxOrNull() ?: 16}-bit",
            ) { RadioButton(selected, null) }
        }
    })
    if (codec != null && codec.rates.size > 1) {
        SectionTitle("Sample rate")
        PillSelector(codec.rates, state.current.rate, { actions.onCodec(state.current.copy(rate = it)) }, Modifier.height(48.dp)) {
            Text(rateLabel(it), style = MaterialTheme.typography.labelLarge, maxLines = 1)
        }
        Explanation("48 kHz suits streamed music. Higher rates only help with Hi-Res files.")
    }
}
