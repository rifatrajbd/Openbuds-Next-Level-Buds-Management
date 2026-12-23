package com.openbuds.app.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.openbuds.app.bt.Connection
import com.openbuds.app.core.*

/** Pages reached from the home screen. */
enum class Destination { MUSIC, SOUND, BASS, GOLDEN_SOUND, FIT, CALIBRATE, DEVICES, TOUCH, MORE, PICKER, SETTINGS, ABOUT }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    connection: Connection,
    state: BudsState,
    onCommand: (BudsCommand) -> Unit,
    onRetry: (address: String) -> Unit,
    onOpen: (Destination) -> Unit,
    /** The Bluetooth codec in use, if known. */
    codec: String? = null,
) {
    val scroll = TopAppBarDefaults.pinnedScrollBehavior()
    Scaffold(
        topBar = {
            TopAppBar(
                title = {},
                actions = {
                    IconButton({ onOpen(Destination.PICKER) }) { Icon(Icons.Rounded.SwapHoriz, "Choose buds") }
                    IconButton({ onOpen(Destination.SETTINGS) }) { Icon(Icons.Rounded.Settings, "Settings") }
                },
                scrollBehavior = scroll,
            )
        },
        snackbarHost = { SnackbarHost(LocalSnackbar.current) },
    ) { padding ->
        PageBody(padding) {
            when (connection) {
                Connection.None -> {
                    Hero(null, "No buds connected", "Choose your buds, or take them out of the case", state)
                    Center { Button({ onOpen(Destination.PICKER) }) { Text("Choose buds") } }
                }
                is Connection.Connecting -> {
                    Hero(connection.name, connection.name, "Connecting", state)
                    Center { LinearProgressIndicator(Modifier.width(160.dp)) }
                }
                is Connection.Failed -> {
                    Hero(connection.name, connection.name, "Couldn't connect. ${connection.reason}", state)
                    Center { Button({ onRetry(connection.address) }) { Text("Try again") } }
                }
                is Connection.Ready -> {
                    Hero(connection.model.name, connection.name, "Connected", state)
                    BatteryRow(state)
                    state.noiseMode?.let { NoiseControl(it, state, onCommand) }
                    Spacer(Modifier.height(16.dp))
                    Menu(connection.model, state, codec, onCommand, onOpen)
                }
            }
        }
    }
}

@Composable
private fun Center(content: @Composable () -> Unit) =
    Box(Modifier.fillMaxWidth().padding(top = 8.dp), Alignment.Center) { content() }

@Composable
private fun Hero(model: String?, name: String, status: String, state: BudsState) {
    Column(Modifier.fillMaxWidth().padding(bottom = 20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        ProductArt(model.orEmpty(), state, Modifier.size(208.dp))
        Spacer(Modifier.height(16.dp))
        Text(
            name, Modifier.semantics { heading() },
            style = MaterialTheme.typography.headlineMedium, textAlign = TextAlign.Center,
        )
        Text(
            status,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

private class Entry(
    val title: String, val status: String?, val icon: ImageVector, val active: Boolean = false, val onClick: () -> Unit,
)

@Composable
private fun Menu(model: BudsModel, state: BudsState, codec: String?, onCommand: (BudsCommand) -> Unit, onOpen: (Destination) -> Unit) {
    var finding by rememberSaveable { mutableStateOf(false) }

    fun onOff(on: Boolean?) = when (on) { true -> "On"; false -> "Off"; null -> null }
    val bassOn = state.toggles[Toggle.DYNAMIC_BASS]
    val golden = state.toggles[Toggle.GOLDEN_SOUND]
    val dual = state.toggles[Toggle.DUAL_DEVICE]
    val adapted = state.toggles[Toggle.EAR_ANC]

    val entries = buildList {
        add(Entry("Music quality", codec ?: "Codec and Tuned", Icons.Rounded.HighQuality) { onOpen(Destination.MUSIC) })
        if (hasEq(model, state)) add(
            Entry("Equaliser", eqName(model, state), Icons.Rounded.Equalizer) { onOpen(Destination.SOUND) }
        )
        if (bassOn != null || state.bass.isNotEmpty()) add(
            Entry(
                Toggle.DYNAMIC_BASS.label,
                onOff(bassOn) ?: state.bass.singleOrNull()?.let { signed(it.level) } ?: "Adjust",
                Toggle.DYNAMIC_BASS.icon, bassOn == true,
            ) { onOpen(Destination.BASS) }
        )
        if (golden != null) add(
            Entry(Toggle.GOLDEN_SOUND.label, onOff(golden), Toggle.GOLDEN_SOUND.icon, golden) { onOpen(Destination.GOLDEN_SOUND) }
        )
        if (Ability.FIT_TEST in state.abilities) add(
            Entry("Ear fit test", "Check your ear tips", Icons.Rounded.Hearing) { onOpen(Destination.FIT) }
        )
        if (Ability.EAR_CALIBRATION in state.abilities) add(
            Entry("Ear calibration", if (adapted == true) "On" else "Tune noise cancelling", Icons.Rounded.NoiseAware, adapted == true) {
                onOpen(Destination.CALIBRATE)
            }
        )
        if (dual != null) add(
            Entry(Toggle.DUAL_DEVICE.label, onOff(dual), Toggle.DUAL_DEVICE.icon, dual) { onOpen(Destination.DEVICES) }
        )
        if (state.touch.isNotEmpty()) add(
            Entry("Touch controls", "Taps and holds", Icons.Rounded.TouchApp) { onOpen(Destination.TOUCH) }
        )
        if (Ability.FIND in state.abilities) add(
            Entry("Find my buds", "Play a sound", Icons.Rounded.Radar) { finding = true }
        )
        add(Entry("More controls", moreSummary(state), Icons.Rounded.Tune) { onOpen(Destination.MORE) })
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        entries.chunked(2).forEach { pair ->
            Row(Modifier.height(IntrinsicSize.Max), Arrangement.spacedBy(8.dp)) {
                pair.forEach {
                    Tile(it.title, it.status, it.icon, it.active, Modifier.weight(1f).fillMaxHeight(), it.onClick)
                }
            }
        }
    }
    if (finding) FindDialog({ onCommand(BudsCommand.FindBuds(it)) }) { finding = false }
}

private fun moreSummary(state: BudsState) =
    if (state.toggles[Toggle.GAME_MODE] == true) "Game mode on" else "Audio and buds options"

@Composable
private fun NoiseControl(mode: NoiseMode, state: BudsState, onCommand: (BudsCommand) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(
        Modifier.fillMaxWidth().padding(top = 16.dp),
        shape = RoundedCornerShape(28.dp),
        color = colors.surfaceContainer,
    ) {
        Column(Modifier.padding(16.dp)) {
            Row(Modifier.padding(start = 4.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Noise control", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                Text(mode.label, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
            }
            val modes = listOf(NoiseMode.ANC, NoiseMode.OFF, NoiseMode.TRANSPARENCY)
            PillSelector(modes, mode, { onCommand(BudsCommand.SetNoise(it)) }, Modifier.height(76.dp)) {
                Icon(it.icon, null)
                Spacer(Modifier.height(4.dp))
                Text(it.shortLabel, style = MaterialTheme.typography.labelLarge, maxLines = 1)
            }
            AnimatedVisibility(mode == NoiseMode.ANC && state.ancLevels.isNotEmpty()) {
                Column {
                    Text(
                        "Strength", Modifier.padding(start = 4.dp, top = 16.dp, bottom = 8.dp),
                        style = MaterialTheme.typography.labelLarge, color = colors.onSurfaceVariant,
                    )
                    PillSelector(
                        state.ancLevels, state.ancLevel,
                        { onCommand(BudsCommand.SetNoise(NoiseMode.ANC, it)) }, Modifier.height(48.dp),
                    ) { Text(it.label, style = MaterialTheme.typography.labelLarge, maxLines = 1) }
                }
            }
        }
    }
}

@Composable
private fun FindDialog(onRing: (Boolean) -> Unit, onClose: () -> Unit) {
    var ringing by rememberSaveable { mutableStateOf(false) }
    val close = {
        if (ringing) onRing(false)
        onClose()
    }
    AlertDialog(
        onDismissRequest = close,
        icon = { Icon(Icons.Rounded.Radar, null) },
        title = { Text(if (ringing) "Playing a sound" else "Find my buds") },
        text = { Text("The sound can be loud. Take the buds out of your ears first.") },
        confirmButton = {
            TextButton({ ringing = !ringing; onRing(ringing) }) { Text(if (ringing) "Stop" else "Play sound") }
        },
        dismissButton = { TextButton(close) { Text("Close") } },
    )
}
