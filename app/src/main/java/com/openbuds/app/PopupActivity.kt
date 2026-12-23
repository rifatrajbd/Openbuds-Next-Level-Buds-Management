package com.openbuds.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.openbuds.app.bt.Connection
import com.openbuds.app.core.BudsState
import com.openbuds.app.ui.BatteryRow
import com.openbuds.app.ui.Buds3D
import com.openbuds.app.ui.OpenBudsTheme
import com.openbuds.app.ui.Pose
import com.openbuds.app.ui.ProductArt
import com.openbuds.app.ui.lookOf
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

/** The card that springs up over other apps when the buds connect. */
class PopupActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            OpenBudsTheme {
                val connection by app.buds.connection.collectAsStateWithLifecycle()
                val live by app.buds.state.collectAsStateWithLifecycle()
                val ready = connection as? Connection.Ready
                // Keep the last content on screen while the card slides away.
                var shown by remember { mutableStateOf(ready) }
                var state by remember { mutableStateOf(live) }
                if (ready != null) {
                    shown = ready
                    state = live
                }
                var open by remember { mutableStateOf(true) }
                LaunchedEffect(ready == null) {
                    if (ready != null) delay(SHOW_MS)
                    open = false
                }
                shown?.let { Popup(open, it.name, it.model.name, state, { open = false }, ::finish) }
                    ?: LaunchedEffect(Unit) { finish() }
            }
        }
    }

    private companion object {
        const val SHOW_MS = 10_000L
    }
}

/** [onGone] runs once the closing animation has finished. */
@Composable
fun Popup(open: Boolean, name: String, model: String, state: BudsState, onClose: () -> Unit, onGone: () -> Unit) {
    val visible = remember { MutableTransitionState(false) }
    visible.targetState = open
    if (visible.isIdle && !visible.currentState && !open) LaunchedEffect(Unit) { onGone() }
    BackHandler(onBack = onClose)

    val dim by animateFloatAsState(if (visible.targetState) 0.4f else 0f, label = "dim")
    var drag by remember { mutableFloatStateOf(0f) }
    Box(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.scrim.copy(alpha = dim)),
        Alignment.BottomCenter,
    ) {
        Box(
            Modifier.fillMaxSize().clearAndSetSemantics {}
                .clickable(remember { MutableInteractionSource() }, null, onClick = onClose)
        )
        AnimatedVisibility(
            visible,
            enter = slideInVertically(spring(dampingRatio = 0.8f, stiffness = 260f)) { it },
            exit = slideOutVertically(tween(250, easing = FastOutLinearInEasing)) { it },
        ) {
            Surface(
                Modifier
                    .navigationBarsPadding()
                    .padding(8.dp)
                    .widthIn(max = 440.dp)
                    .offset { IntOffset(0, drag.roundToInt()) }
                    .draggable(
                        rememberDraggableState { drag = (drag + it).coerceAtLeast(0f) }, Orientation.Vertical,
                        onDragStopped = { velocity ->
                            if (drag > 200 || velocity > 1500) onClose()
                            else animate(drag, 0f) { value, _ -> drag = value }
                        },
                    ),
                shape = RoundedCornerShape(36.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
            ) { PopupCard(name, model, state, onClose) }
        }
    }
}

@Composable
private fun PopupCard(name: String, model: String, state: BudsState, onClose: () -> Unit) {
    var showBattery by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(450)
        showBattery = true
    }
    Box(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = 20.dp, vertical = 28.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                name, Modifier.padding(horizontal = 40.dp),
                style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center,
            )
            Text("Connected", color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(12.dp))
            val flat = @Composable { ProductArt(model, state, Modifier.size(248.dp), onStage = false) }
            val look = lookOf(model)
            if (look == null) flat()
            else Buds3D(look, Pose.of(state), Modifier.fillMaxWidth().height(272.dp), fallback = flat)
            Spacer(Modifier.height(20.dp))
            BatteryRow(state, shown = showBattery)
        }
        FilledTonalIconButton(onClose, Modifier.align(Alignment.TopEnd).padding(12.dp)) {
            Icon(Icons.Rounded.Close, "Close")
        }
    }
}
