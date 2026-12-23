package com.openbuds.app.ui

import androidx.compose.animation.*
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.openbuds.app.bt.PairedDevice
import com.openbuds.app.core.BudsState
import kotlinx.coroutines.delay

enum class SetupStep { WELCOME, BLUETOOTH, BUDS, POPUP, DONE }

/** What the main button does, and an optional way round it. */
class SetupActions(val label: String, val onMain: () -> Unit, val skip: String? = null, val onSkip: () -> Unit = {})

/**
 * First-run setup. The 3D buds stay on stage the whole way through and act out each step,
 * while the words change underneath.
 */
@Composable
fun SetupScreen(
    step: SetupStep,
    /** The chosen buds' name, once there is one. */
    chosen: String?,
    devices: List<PairedDevice>,
    actions: SetupActions,
    onPick: (PairedDevice) -> Unit,
) {
    var pose by remember { mutableStateOf(Pose.Shut) }
    LaunchedEffect(step) {
        when (step) {
            SetupStep.WELCOME -> {
                delay(500)
                pose = Pose.Out
            }
            SetupStep.BLUETOOTH -> pose = Pose.Docked
            SetupStep.BUDS -> pose = Pose.Out
            // Acts out what the popup is for: open the case, and there they are.
            SetupStep.POPUP -> while (true) {
                pose = Pose.Shut
                delay(2200)
                pose = Pose.Docked
                delay(2600)
            }
            SetupStep.DONE -> pose = Pose.Out
        }
    }
    val stage = @Composable { modifier: Modifier ->
        Box(modifier, Alignment.Center) {
            Cookie(Modifier.fillMaxHeight(0.92f).aspectRatio(1f, matchHeightConstraintsFirst = true)) {}
            val look = if (chosen == null) defaultLook else lookOf(chosen)
            if (look == null) ProductArt(chosen!!, BudsState(), Modifier.fillMaxSize().padding(24.dp), onStage = false)
            else Buds3D(look, pose, Modifier.fillMaxSize(), spinKey = step to chosen) {
                ProductArt(chosen.orEmpty(), BudsState(), Modifier.fillMaxSize().padding(24.dp), onStage = false)
            }
        }
    }
    val words = @Composable { modifier: Modifier ->
        AnimatedContent(
            step, modifier,
            transitionSpec = {
                val way = if (targetState > initialState) 1 else -1
                (slideInHorizontally(spring(0.85f, 300f)) { way * it / 3 } + fadeIn()) togetherWith
                    (slideOutHorizontally { -way * it / 3 } + fadeOut())
            },
            label = "words",
        ) { Words(it, chosen, devices, onPick) }
    }
    Surface(Modifier.fillMaxSize()) {
        BoxWithConstraints(Modifier.safeDrawingPadding()) {
            if (maxWidth > maxHeight) Row(Modifier.padding(24.dp)) {
                stage(Modifier.weight(1f).fillMaxHeight())
                Spacer(Modifier.width(24.dp))
                Column(Modifier.weight(1f).fillMaxHeight()) {
                    words(Modifier.weight(1f))
                    Controls(step, actions)
                }
            } else Column(Modifier.padding(24.dp)) {
                stage(Modifier.weight(1f).fillMaxWidth())
                Spacer(Modifier.height(24.dp))
                words(Modifier.fillMaxWidth().height(248.dp))
                Controls(step, actions)
            }
        }
    }
}

@Composable
private fun Words(step: SetupStep, chosen: String?, devices: List<PairedDevice>, onPick: (PairedDevice) -> Unit) {
    val (title, text) = when (step) {
        SetupStep.WELCOME -> "Get more from your buds" to
            "Noise control, sound, touch controls and battery levels for your realme Buds, all in one place."
        SetupStep.BLUETOOTH -> "Connect over Bluetooth" to
            "Bluetooth lets OpenBuds read battery levels and change settings on your buds. Notifications keep the battery in view."
        SetupStep.BUDS -> if (devices.isEmpty()) "Pair your buds" to
            "Open the case near your phone and pair in Bluetooth settings, then come back here."
        else "Choose your buds" to null
        SetupStep.POPUP -> "Open the case, see the battery" to
            "A card slides up when your buds connect. To show it over other apps, Android needs your permission."
        SetupStep.DONE -> "You're all set" to
            (chosen?.let { "$it will connect by itself from now on." } ?: "Choose your buds from the home screen whenever you're ready.")
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            title, Modifier.semantics { heading() },
            style = MaterialTheme.typography.headlineMedium, textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(12.dp))
        if (text != null) Text(
            text, style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center,
        )
        if (step == SetupStep.BUDS && devices.isNotEmpty()) RowGroup(devices.map { device ->
            {
                ListItem(
                    headlineContent = { Text(device.name) },
                    modifier = Modifier.clickable { onPick(device) },
                    leadingContent = {
                        val name = device.model?.name.orEmpty()
                        if (pictureOf(name) != null) ProductThumbnail(name) else Icon(Icons.Rounded.Headphones, null)
                    },
                    trailingContent = { RadioButton(device.name == chosen, null) },
                    colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                )
            }
        })
    }
}

@Composable
private fun Controls(step: SetupStep, actions: SetupActions) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        val place = "Step ${step.ordinal + 1} of ${SetupStep.entries.size}"
        Row(Modifier.padding(vertical = 16.dp).clearAndSetSemantics { contentDescription = place }, Arrangement.spacedBy(8.dp)) {
            for (each in SetupStep.entries) {
                val width by animateDpAsState(if (each == step) 24.dp else 8.dp, spring(0.7f, 400f), label = "dot")
                val color = if (each == step) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
                Box(Modifier.size(width, 8.dp).background(color, CircleShape))
            }
        }
        Button(actions.onMain, Modifier.fillMaxWidth().height(56.dp)) {
            Text(actions.label, style = MaterialTheme.typography.titleMedium)
        }
        // Keeps its height when empty, so the main button doesn't jump between steps.
        Box(Modifier.height(56.dp), Alignment.Center) {
            actions.skip?.let { TextButton(actions.onSkip) { Text(it) } }
        }
    }
}
