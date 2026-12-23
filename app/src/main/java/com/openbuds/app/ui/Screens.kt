package com.openbuds.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.openbuds.app.bt.PairedDevice
import com.openbuds.app.core.*

@Composable
fun MessageScreen(icon: ImageVector, title: String, text: String, action: String, onAction: () -> Unit) {
    Surface(Modifier.fillMaxSize()) {
        Column(
            Modifier.safeDrawingPadding().padding(32.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Icon(icon, null, Modifier.size(64.dp), tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.height(24.dp))
            Text(title, style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
            Spacer(Modifier.height(8.dp))
            Text(
                text,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(24.dp))
            Button(onAction) { Text(action) }
        }
    }
}

@Composable
fun TouchScreen(model: BudsModel, touch: Map<TouchSlot, TouchAction>, onCommand: (BudsCommand) -> Unit, onBack: () -> Unit) {
    var editing by remember { mutableStateOf<TouchSlot?>(null) }
    Page("Touch controls", onBack) {
        touch.entries.groupBy { it.key.side }.toSortedMap().forEach { (side, slots) ->
            SectionTitle(side.label)
            RowGroup(slots.sortedBy { it.key.gesture }.map { (slot, action) ->
                { Row(slot.gesture.label, Modifier.clickable { editing = slot }, action.label, action.icon) }
            })
        }
    }
    editing?.let { slot ->
        AlertDialog(
            onDismissRequest = { editing = null },
            title = { Text("${slot.side.label}: ${slot.gesture.label.lowercase()}") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()).selectableGroup()) {
                    model.actionsFor(slot).forEach { action ->
                        val selected = action == touch[slot]
                        Row(
                            Modifier.fillMaxWidth().heightIn(min = 48.dp).selectable(selected, role = Role.RadioButton) {
                                if (!selected) onCommand(BudsCommand.SetTouch(slot, action))
                                editing = null
                            },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(selected, null)
                            Text(action.label, Modifier.padding(start = 16.dp), style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                }
            },
            confirmButton = { TextButton({ editing = null }) { Text("Cancel") } },
        )
    }
}

@Composable
fun PickerScreen(
    devices: List<PairedDevice>,
    onPick: (PairedDevice) -> Unit,
    onAdopt: (PairedDevice) -> Unit,
    onPair: () -> Unit,
    onBack: () -> Unit,
) {
    var asking by remember { mutableStateOf<PairedDevice?>(null) }
    val (supported, others) = devices.partition { it.model != null }
    Page("Choose buds", onBack) {
        if (supported.isEmpty()) {
            Guide(
                Icons.Rounded.BluetoothSearching, "No realme Buds found",
                "Pair them in your phone's Bluetooth settings, then come back.",
            ) { Button(onPair) { Text("Open Bluetooth settings") } }
        } else {
            SectionTitle("Supported")
            RowGroup(supported.map { device ->
                {
                    val model = device.model!!
                    val detail = if (model.known) null else "Features are detected when it connects"
                    if (pictureOf(model.name) == null) {
                        Row(device.name, Modifier.clickable { onPick(device) }, detail, Icons.Rounded.Headphones)
                    } else ListItem(
                        headlineContent = { Text(device.name) },
                        modifier = Modifier.clickable { onPick(device) },
                        leadingContent = { ProductThumbnail(model.name) },
                        colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                    )
                }
            })
            Spacer(Modifier.height(16.dp))
            OutlinedButton(onPair) { Text("Pair new buds") }
        }
        if (others.isNotEmpty()) {
            SectionTitle("Other audio devices")
            RowGroup(others.map { device ->
                { Row(device.name, Modifier.clickable { asking = device }, "Not recognised", Icons.Rounded.Bluetooth) }
            })
        }
    }
    asking?.let { device ->
        AlertDialog(
            onDismissRequest = { asking = null },
            title = { Text("Are these realme Buds?") },
            text = { Text("Only continue if \"${device.name}\" is a pair of realme Buds that was renamed. Other brands aren't supported yet.") },
            confirmButton = { TextButton({ asking = null; onAdopt(device) }) { Text("Yes, connect") } },
            dismissButton = { TextButton({ asking = null }) { Text("Cancel") } },
        )
    }
}

@Composable
fun MoreScreen(state: BudsState, onCommand: (BudsCommand) -> Unit, onBack: () -> Unit) = Page("More controls", onBack) {
    @Composable
    fun group(title: String, vararg toggles: Toggle) {
        val present = toggles.filter { it in state.toggles }
        if (present.isEmpty()) return
        SectionTitle(title)
        RowGroup(present.map { toggle ->
            {
                SwitchRow(toggle.label, toggle.description, toggle.icon, state.toggles.getValue(toggle)) {
                    onCommand(BudsCommand.SetToggle(toggle, it))
                }
            }
        })
    }
    group("Audio", Toggle.HI_RES, Toggle.SPATIAL, Toggle.VOICE, Toggle.GAME_MODE)
    group("Buds", Toggle.WEAR, Toggle.WIND)
    state.firmware?.let {
        SectionTitle("About")
        RowGroup(listOf { Row("Firmware", detail = it, icon = Icons.Rounded.Memory) })
    }
}

@Composable
fun HostsScreen(state: BudsState, onCommand: (BudsCommand) -> Unit, onBack: () -> Unit) {
    var forgetting by remember { mutableStateOf<HostDevice?>(null) }
    Page(Toggle.DUAL_DEVICE.label, onBack) {
        val on = state.toggles[Toggle.DUAL_DEVICE] == true
        MainSwitch("Use dual connection", on) { onCommand(BudsCommand.SetToggle(Toggle.DUAL_DEVICE, it)) }
        Explanation("Sound switches to whichever device starts playing. To add one, open the case next to it and pair.")
        if (state.hosts.isEmpty()) return@Page
        SectionTitle("Your devices")
        RowGroup(state.hosts.map { host ->
            {
                val status = if (host.connected) "Connected" else "Not connected"
                Row(
                    host.name.ifBlank { host.address },
                    detail = if (host.isThisPhone) "This phone" else status,
                    icon = if (host.isThisPhone) Icons.Rounded.Smartphone else Icons.Rounded.Devices,
                ) {
                    if (!host.isThisPhone) Row {
                        val action = if (host.connected) HostAction.DISCONNECT else HostAction.CONNECT
                        TextButton({ onCommand(BudsCommand.ManageHost(host.address, action)) }) {
                            Text(if (host.connected) "Disconnect" else "Connect")
                        }
                        IconButton({ forgetting = host }) { Icon(Icons.Rounded.Delete, "Forget ${host.name}") }
                    }
                }
            }
        })
    }
    forgetting?.let { host ->
        AlertDialog(
            onDismissRequest = { forgetting = null },
            title = { Text("Forget ${host.name}?") },
            text = { Text("You'll need to pair the buds with it again to use them together.") },
            confirmButton = {
                TextButton({ forgetting = null; onCommand(BudsCommand.ManageHost(host.address, HostAction.FORGET)) }) { Text("Forget") }
            },
            dismissButton = { TextButton({ forgetting = null }) { Text("Cancel") } },
        )
    }
}

@Composable
fun SettingsScreen(
    popup: Boolean,
    popupAllowed: Boolean,
    onPopup: (Boolean) -> Unit,
    onAllowPopup: () -> Unit,
    version: String,
    onAbout: () -> Unit,
    onBack: () -> Unit,
) = Page("Settings", onBack) {
    SectionTitle("Connection popup")
    RowGroup(buildList {
        add {
            SwitchRow("Show popup", "See battery levels when your buds connect", Icons.Rounded.BatteryFull, popup, onPopup)
        }
        if (popup && !popupAllowed) add {
            Row(
                "Allow display over other apps", Modifier.clickable(onClick = onAllowPopup),
                "Android needs this to show the popup while you use other apps", Icons.Rounded.Layers,
            ) { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null) }
        }
    })
    SectionTitle("About")
    RowGroup(listOf(
        { Row("OpenBuds $version", detail = "An independent app, not made or endorsed by realme", icon = Icons.Rounded.Info) },
        {
            Row("About me", Modifier.clickable(onClick = onAbout), "Md Rifat Hossan, who made this app", Icons.Rounded.Person) {
                Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null)
            }
        },
    ))
}
