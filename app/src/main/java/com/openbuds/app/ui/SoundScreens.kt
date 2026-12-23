package com.openbuds.app.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.openbuds.app.core.*
import kotlin.math.roundToInt

private const val MAX_CUSTOM = 3
private val newBands = listOf(62, 250, 1000, 4000, 8000, 16000).map { EqBand(it, 0) }

fun signed(level: Int) = if (level > 0) "+$level" else "$level"

fun hasEq(model: BudsModel, state: BudsState) =
    state.customEqs != null || (state.eq != null && model.eqPresets.isNotEmpty())

fun eqName(model: BudsModel, state: BudsState): String =
    state.customEqs?.firstOrNull { it.id == state.eq }?.name ?: state.eq?.let(model.eqPresets::getOrNull) ?: "Choose a sound"

/** A slider that reports only where it was released, because each change goes to the buds. */
@Composable
private fun LevelSlider(label: String, level: Int, min: Int, max: Int, enabled: Boolean = true, onSet: (Int) -> Unit) {
    var position by remember(level) { mutableFloatStateOf(level.toFloat()) }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.width(72.dp), style = MaterialTheme.typography.labelLarge)
        Slider(
            value = position,
            onValueChange = { position = it },
            onValueChangeFinished = { onSet(position.roundToInt()) },
            modifier = Modifier.weight(1f).semantics { contentDescription = label },
            enabled = enabled,
            valueRange = min.toFloat()..max.toFloat().coerceAtLeast(min + 1f),
            steps = (max - min - 1).coerceAtLeast(0),
        )
        Text(
            signed(position.roundToInt()), Modifier.width(40.dp),
            style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.End,
        )
    }
}

@Composable
private fun SliderCard(content: @Composable ColumnScope.() -> Unit) = RowGroup(listOf {
    Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), content = content)
})

private fun frequencyLabel(hz: Int) = if (hz >= 1000) "${hz / 1000} kHz" else "$hz Hz"

@Composable
fun EqualiserScreen(model: BudsModel, state: BudsState, onCommand: (BudsCommand) -> Unit, onBack: () -> Unit) =
    Page("Equaliser", onBack) {
        @Composable
        fun choice(id: Int, name: String, trailing: @Composable (() -> Unit)? = null) = ListItem(
            headlineContent = { Text(name) },
            modifier = Modifier.selectable(id == state.eq, role = Role.RadioButton) { onCommand(BudsCommand.SelectEq(id)) },
            leadingContent = { RadioButton(id == state.eq, null) },
            trailingContent = trailing,
            colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        )

        if (model.eqPresets.isNotEmpty()) {
            SectionTitle("Presets")
            RowGroup(model.eqPresets.mapIndexed { id, name -> { choice(id, name) } })
        }

        val customs = state.customEqs ?: return@Page
        SectionTitle("Your own")
        if (customs.isEmpty()) Explanation("Shape the sound yourself. Your equaliser is saved on the buds, so it works on every device.")
        else RowGroup(customs.map { eq ->
            {
                choice(eq.id, eq.name) {
                    IconButton({ onCommand(BudsCommand.DeleteEq(eq)) }) { Icon(Icons.Rounded.Delete, "Delete ${eq.name}") }
                }
            }
        })
        customs.firstOrNull { it.id == state.eq }?.let { eq ->
            Spacer(Modifier.height(16.dp))
            SliderCard {
                eq.bands.forEachIndexed { i, band ->
                    LevelSlider(frequencyLabel(band.frequency), band.gain, eq.min, eq.max) { gain ->
                        val bands = eq.bands.toMutableList().also { it[i] = band.copy(gain = gain) }
                        onCommand(BudsCommand.SaveEq(eq.copy(bands = bands)))
                    }
                }
            }
        }
        if (customs.size < MAX_CUSTOM) {
            Spacer(Modifier.height(16.dp))
            FilledTonalButton({
                val name = (1..MAX_CUSTOM).map { "Custom $it" }.first { n -> customs.none { it.name == n } }
                onCommand(BudsCommand.SaveEq(CustomEq(0, name, -6, 6, newBands)))
            }) {
                Icon(Icons.Rounded.Add, null, Modifier.size(ButtonDefaults.IconSize))
                Spacer(Modifier.width(ButtonDefaults.IconSpacing))
                Text("Create your own")
            }
        }
    }

@Composable
fun BassScreen(state: BudsState, onCommand: (BudsCommand) -> Unit, onBack: () -> Unit) =
    Page(Toggle.DYNAMIC_BASS.label, onBack) {
        val on = state.toggles[Toggle.DYNAMIC_BASS]
        if (on != null) MainSwitch("Use dynamic bass", on) { onCommand(BudsCommand.SetToggle(Toggle.DYNAMIC_BASS, it)) }
        Explanation(Toggle.DYNAMIC_BASS.description)
        if (state.bass.isNotEmpty()) {
            SectionTitle(if (state.bass.size == 1) "Strength" else "Levels")
            SliderCard {
                state.bass.forEach { band ->
                    val label = when (band.band) { 0 -> "Bass"; 1 -> "Low"; 2 -> "Mid"; else -> "High" }
                    LevelSlider(label, band.level, band.min, band.max, on != false) {
                        onCommand(BudsCommand.SetBass(band.copy(level = it)))
                    }
                }
            }
        }
    }
