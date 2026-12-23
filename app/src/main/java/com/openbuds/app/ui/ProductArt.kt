package com.openbuds.app.ui

import androidx.annotation.DrawableRes
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import com.openbuds.app.R
import com.openbuds.app.core.BudsState
import com.openbuds.app.core.Catalog
import com.openbuds.app.core.EarState
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Product pictures, by catalog name. They are realme's own images: get permission
 * before distributing the app, or delete this map's entries to fall back to [BudsIcons].
 */
private val pictures = mapOf(
    "realme Buds Air8 Pro" to R.drawable.product_air8_pro,
    "realme Buds Air8" to R.drawable.product_air8,
    "realme Buds Air7 Pro" to R.drawable.product_air7_pro,
    "realme Buds Air7" to R.drawable.product_air7,
    "realme Buds Air6 Pro" to R.drawable.product_air6_pro,
    "realme Buds Air6" to R.drawable.product_air6,
    "realme Buds T500 Pro" to R.drawable.product_t500_pro,
    "realme Buds T310" to R.drawable.product_t310,
    "realme Buds T300" to R.drawable.product_t300,
    "realme Buds T200" to R.drawable.product_t200,
    "realme Buds T200 Lite" to R.drawable.product_t200_lite,
    "realme Buds T110" to R.drawable.product_t110,
    "realme Buds T100" to R.drawable.product_t100,
    "realme Buds T01" to R.drawable.product_t01,
    "realme Buds Clip" to R.drawable.product_clip,
    "realme Buds Wireless 3" to R.drawable.product_wireless_3,
    "realme Buds Wireless 3 Neo" to R.drawable.product_wireless_3_neo,
    "realme Buds Wireless 5 ANC" to R.drawable.product_wireless_5_anc,
    "realme Buds Wireless 6 Neo" to R.drawable.product_wireless_6_neo,
)

val picturedModels get() = pictures.keys

@DrawableRes
fun pictureOf(name: String): Int? = pictures[Catalog.match(name)?.name]

/** A small still picture for lists, or null for models without one. */
@Composable
fun ProductThumbnail(name: String) {
    pictureOf(name)?.let { Image(painterResource(it), null, Modifier.size(56.dp)) }
}

private const val IDLE_MS = 14_000f

/**
 * The buds themselves: they spring up, swing round to face you, then hover for a moment.
 * [onStage] adds the turning shape behind them.
 */
@Composable
fun ProductArt(name: String, state: BudsState, modifier: Modifier = Modifier, onStage: Boolean = true) {
    val picture = pictureOf(name)
    val entrance = remember(picture) { Animatable(0f) }
    LaunchedEffect(picture) { entrance.animateTo(1f, spring(dampingRatio = 0.6f, stiffness = 90f)) }

    val inCase = state.leftEar == EarState.IN_CASE && state.rightEar == EarState.IN_CASE
    // Moves for a while, then comes to rest: endless motion would redraw the whole screen for as long as it's open.
    val idle = remember(picture) { Animatable(0f) }
    LaunchedEffect(picture, inCase) {
        if (idle.value == 1f) idle.snapTo(0f)
        idle.animateTo(1f, tween((IDLE_MS * (1 - idle.value)).toInt(), easing = LinearEasing))
    }
    // Grows from nothing and fades back to it, so there's no jolt at either end.
    fun swell() = (1 - cos(2 * PI.toFloat() * idle.value)) / 2
    fun hover() = swell() * sin(idle.value * IDLE_MS / 5200 * 2 * PI.toFloat())
    fun turn() = swell() * sin(idle.value * IDLE_MS / 8200 * 2 * PI.toFloat())

    val shadow = MaterialTheme.colorScheme.scrim

    Box(modifier, Alignment.Center) {
        if (onStage) Cookie(Modifier.fillMaxSize().graphicsLayer {
            rotationZ = 45 * swell()
            scaleX = entrance.value
            scaleY = entrance.value
        }) {}
        if (picture == null) {
            BudsIcons(state, Modifier.graphicsLayer {
                translationY = hover() * 4.dp.toPx()
                scaleX = entrance.value
                scaleY = entrance.value
            })
            return@Box
        }
        Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
            Image(
                painterResource(picture), null,
                Modifier.weight(1f).fillMaxWidth().padding(8.dp).graphicsLayer {
                    val e = entrance.value
                    alpha = (e * 2).coerceIn(0f, 1f)
                    scaleX = 0.6f + 0.4f * e
                    scaleY = 0.6f + 0.4f * e
                    translationY = (1 - e) * 80.dp.toPx() + hover() * 4.dp.toPx()
                    // Resting buds sit straighter than buds in use.
                    rotationY = (1 - e) * -70f + turn() * (if (inCase) 4f else 9f)
                    cameraDistance = 14f * density
                },
            )
            Canvas(Modifier.width(140.dp).height(10.dp)) {
                // Tighter as the buds come down.
                val spread = (0.8f + 0.08f * hover()) * entrance.value.coerceIn(0f, 1f)
                scale(spread, spread * size.height / size.width) {
                    val fade = Brush.radialGradient(listOf(shadow.copy(alpha = 0.3f), Color.Transparent), radius = size.width / 2)
                    drawCircle(fade, size.width / 2)
                }
            }
        }
    }
}
