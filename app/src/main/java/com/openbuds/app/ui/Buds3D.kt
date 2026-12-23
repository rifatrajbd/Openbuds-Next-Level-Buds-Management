package com.openbuds.app.ui

import androidx.compose.animation.core.*
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.viewinterop.AndroidView
import com.openbuds.app.core.BudsState
import com.openbuds.app.core.Catalog
import com.openbuds.app.core.EarState
import com.openbuds.app.three.CaseStyle.*
import com.openbuds.app.three.Look
import com.openbuds.app.three.Shapes
import com.openbuds.app.three.Stage
import com.openbuds.app.three.StageView
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val looks = mapOf(
    "Air8 Pro" to Look(CLAMSHELL, 0x1D1D20, 0x17171A),
    "Air8" to Look(CLAMSHELL, 0xE3CF9F, 0xDCC797),
    "Air7 Pro" to Look(CLAMSHELL, 0x9C2A26, 0x19191B, bud = 0x8E2522, stem = 0xD9917C),
    "Air7" to Look(CLAMSHELL, 0xE6E0D6, 0xDDD6CA),
    "Air6 Pro" to Look(PEBBLE, 0x8C877D, 0x3A3833, bud = 0x68645C, stem = 0xB0AA9F, metallic = 0.8f),
    "Air6" to Look(PEBBLE, 0xDCDCDD, 0xEE7A22, bud = 0xE9E9EA, stem = 0xC9C9CC, metallic = 0.35f),
    "T500 Pro" to Look(BOX, 0xF2CF2E, 0x1B1B1D),
    "T310" to Look(BOX, 0xD3D3F3, 0xC6C6EA),
    "T300" to Look(BOX, 0x3A3A3C, 0xB9AD8C, bud = 0x2B2B2D),
    "T200" to Look(BOX, 0xC3BDF4, 0x9D95DC),
    "T200 Lite" to Look(PEBBLE, 0x8F8FE6, 0x4A4A94),
    "T110" to Look(PEBBLE, 0xD3EDBE, 0xAEB9BF),
    "T100" to Look(PEBBLE, 0x202022, 0xF5BC1C),
    "T01" to Look(PEBBLE, 0x2B2B2D, 0xE0A63A),
).mapKeys { "realme Buds ${it.key}" }

val defaultLook = Look(PEBBLE, 0xE4E5E8, 0xC9CBD1)

/** How a model looks in 3D, or null for neckbands and clip-ons, which come without this kind of case. */
fun lookOf(name: String): Look? {
    if (name.contains("wireless", true) || name.contains("clip", true)) return null
    return looks[Catalog.match(name)?.name] ?: defaultLook
}

val modelsWithLooks get() = looks.keys

data class Pose(val open: Boolean, val leftOut: Boolean = false, val rightOut: Boolean = leftOut) {
    companion object {
        val Shut = Pose(false)
        val Docked = Pose(true)
        val Out = Pose(open = true, leftOut = true)

        /** An open case, holding whichever buds are really in it. */
        fun of(state: BudsState) = Pose(true, state.leftEar != EarState.IN_CASE, state.rightEar != EarState.IN_CASE)
    }
}

/**
 * The case and buds in 3D. Changing [pose] opens or shuts the lid and moves the buds,
 * changing [spinKey] twirls everything once, and dragging sideways turns it.
 */
@Composable
fun Buds3D(look: Look, pose: Pose, modifier: Modifier = Modifier, spinKey: Any? = null, fallback: @Composable () -> Unit = {}) {
    var failed by remember { mutableStateOf(false) }
    var stage by remember { mutableStateOf<Stage?>(null) }
    LaunchedEffect(look) {
        val shapes = Shapes.of(look.style)
        stage?.also { it.shapes = shapes; it.look = look } ?: run { stage = Stage(look, shapes) }
    }

    Box(modifier, Alignment.Center) {
        val ready = stage
        if (failed) {
            fallback()
            return@Box
        }
        if (ready == null) return@Box

        val lid = remember { Animatable(0f) }
        val left = remember { Animatable(0f) }
        val right = remember { Animatable(0f) }
        val size = remember { Animatable(0.55f) }
        val spin = remember { Animatable(-120f) }
        val drag = remember { Animatable(0f) }
        val scope = rememberCoroutineScope()

        LaunchedEffect(Unit) { size.animateTo(1f, spring(0.65f, 120f)) }
        LaunchedEffect(spinKey) {
            if (spin.value == 0f) spin.snapTo(-360f)
            spin.animateTo(0f, spring(0.85f, 28f))
        }
        LaunchedEffect(pose) {
            val rise = spring<Float>(0.72f, 55f)
            if (pose.open) {
                launch { lid.animateTo(1f, spring(0.62f, 70f)) }
                // Let the lid clear the buds first.
                if (lid.value < 0.5f) delay(380)
                launch { left.animateTo(if (pose.leftOut) 1f else 0f, rise) }
                delay(130)
                right.animateTo(if (pose.rightOut) 1f else 0f, rise)
            } else {
                val settle = tween<Float>(520, easing = FastOutSlowInEasing)
                val other = launch { left.animateTo(0f, settle) }
                right.animateTo(0f, settle)
                other.join()
                lid.animateTo(0f, tween(420, easing = FastOutSlowInEasing))
            }
        }
        LaunchedEffect(ready) {
            snapshotFlow { floatArrayOf(lid.value, left.value, right.value, size.value, spin.value + drag.value) }.collect {
                ready.lid = it[0].coerceAtLeast(0f)
                ready.left = it[1].coerceAtLeast(0f)
                ready.right = it[2].coerceAtLeast(0f)
                ready.size = it[3]
                ready.turn = it[4]
            }
        }
        AndroidView(
            { StageView(it, ready) { failed = true } },
            Modifier.fillMaxSize().pointerInput(Unit) {
                val release = { scope.launch { drag.animateTo(0f, spring(0.6f, 40f)) }; Unit }
                detectHorizontalDragGestures(onDragEnd = release, onDragCancel = release) { _, amount ->
                    scope.launch { drag.snapTo(drag.value + amount / density / 1.6f) }
                }
            },
        )
    }
}
