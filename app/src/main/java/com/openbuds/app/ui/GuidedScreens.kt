package com.openbuds.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.openbuds.app.core.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt
import kotlin.random.Random

private const val TEST_TIMEOUT_MS = 20_000L

@Composable
fun FitScreen(events: Flow<BudsEvent>, onCommand: (BudsCommand) -> Unit, onBack: () -> Unit) {
    var running by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<BudsEvent.FitResult?>(null) }
    LaunchedEffect(events) {
        events.collect {
            if (it is BudsEvent.FitResult && running) { result = it; running = false }
            if (it is BudsEvent.Refused && it.command is BudsCommand.FitTest) running = false
        }
    }
    StopWhenLeaving({ running }) { onCommand(BudsCommand.FitTest(false)) }
    if (running) LaunchedEffect(Unit) {
        delay(TEST_TIMEOUT_MS)
        onCommand(BudsCommand.FitTest(false))
        result = BudsEvent.FitResult(null, null)
        running = false
    }
    val start = { result = null; running = true; onCommand(BudsCommand.FitTest(true)) }

    Page("Ear fit test", onBack) {
        val done = result
        when {
            running -> Guide(Icons.Rounded.Hearing, "Checking the fit", "The buds are playing a short sound. Keep still for a few seconds.", busy = true) {}
            done == null -> Guide(
                Icons.Rounded.Hearing, "Find your best ear tips",
                "A good seal gives you deeper bass and better noise cancelling. Put both buds in and pause your music.",
            ) { Button(start) { Text("Start test") } }
            else -> {
                val good = done.left == Fit.GOOD && done.right == Fit.GOOD
                Guide(
                    if (good) Icons.Rounded.Check else Icons.Rounded.Hearing,
                    if (good) "Great fit" else "Try adjusting your buds",
                    if (good) "Both buds are sealing well."
                    else "Twist them gently into place, or try a different size of ear tip, then test again.",
                ) { Button(start) { Text("Test again") } }
                Spacer(Modifier.height(24.dp))
                RowGroup(listOf({ Row("Left bud", detail = done.left.label) }, { Row("Right bud", detail = done.right.label) }))
            }
        }
    }
}

@Composable
fun CalibrateScreen(state: BudsState, events: Flow<BudsEvent>, onCommand: (BudsCommand) -> Unit, onBack: () -> Unit) {
    var running by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<Calibration?>(null) }
    LaunchedEffect(events) {
        events.collect {
            if (it is BudsEvent.CalibrationResult && running) { result = it.result; running = false }
            if (it is BudsEvent.Refused && it.command is BudsCommand.CalibrateAnc) running = false
        }
    }
    StopWhenLeaving({ running }) { onCommand(BudsCommand.CalibrateAnc(false)) }
    if (running) LaunchedEffect(Unit) {
        delay(TEST_TIMEOUT_MS)
        onCommand(BudsCommand.CalibrateAnc(false))
        result = Calibration.FAILED
        running = false
    }
    val start = { result = null; running = true; onCommand(BudsCommand.CalibrateAnc(true)) }

    Page("Ear calibration", onBack) {
        val done = result
        state.toggles[Toggle.EAR_ANC]?.let { on ->
            // Only calibrating can turn this on.
            if (on) MainSwitch("Use calibration", true) { onCommand(BudsCommand.SetToggle(Toggle.EAR_ANC, it)) }
        }
        when {
            running -> Guide(Icons.Rounded.NoiseAware, "Measuring your ears", "Keep your head still and stay quiet.", busy = true) {}
            done == null -> Guide(
                Icons.Rounded.NoiseAware, "Noise cancelling made for your ears",
                "The buds measure the shape of your ear canal and adjust to it. Put both buds in, pause your music, and find a place with some steady background noise.",
            ) { Button(start) { Text("Start") } }
            else -> Guide(
                if (done == Calibration.DONE) Icons.Rounded.Check else Icons.Rounded.NoiseAware,
                if (done == Calibration.DONE) "All set" else "That didn't work", done.message,
            ) { Button(start) { Text(if (done == Calibration.DONE) "Calibrate again" else "Try again") } }
        }
    }
}

private const val TONES = 6

@Composable
fun GoldenSoundScreen(state: BudsState, events: Flow<BudsEvent>, onCommand: (BudsCommand) -> Unit, onBack: () -> Unit) {
    var step by remember { mutableIntStateOf(-1) }
    var stop by remember { mutableIntStateOf(HearingLevels.START) }
    var problem by remember { mutableStateOf<String?>(null) }
    var saved by remember { mutableStateOf(false) }
    val levels = remember { mutableStateListOf<Int>() }
    val testing = step >= 0

    fun end(why: String?) {
        step = -1
        problem = why
        onCommand(BudsCommand.HearingTest(false))
    }
    LaunchedEffect(events) {
        events.collect {
            if (step >= 0 && it is BudsEvent.HearingInterrupted) end(it.reason.message)
            if (step >= 0 && it is BudsEvent.Refused &&
                (it.command == BudsCommand.HearingTest(true) || it.command is BudsCommand.PlayTone)
            ) end(it.message)
            if (it is BudsEvent.Refused && it.command is BudsCommand.SaveHearing) { saved = false; problem = it.message }
        }
    }
    StopWhenLeaving({ step >= 0 }) { onCommand(BudsCommand.HearingTest(false)) }
    BackHandler(testing) { end(null) }

    val side = if (step < TONES) Side.LEFT else Side.RIGHT
    if (testing) LaunchedEffect(step, stop) {
        // Wait for the slider to settle, so the buds aren't flooded.
        delay(250)
        onCommand(BudsCommand.PlayTone(side, step % TONES + 1, HearingLevels.stops[stop]))
    }

    Page(Toggle.GOLDEN_SOUND.label, if (testing) ({ end(null) }) else onBack) {
        if (!testing) {
            state.toggles[Toggle.GOLDEN_SOUND]?.let { on ->
                MainSwitch("Use Golden Sound", on) { onCommand(BudsCommand.SetToggle(Toggle.GOLDEN_SOUND, it)) }
            }
            if (Ability.HEARING_TEST !in state.abilities) return@Page Explanation(Toggle.GOLDEN_SOUND.description)
            Guide(
                if (saved) Icons.Rounded.Check else Icons.Rounded.GraphicEq,
                problem?.let { "The test stopped" } ?: if (saved) "Your sound is ready" else "Sound made for your hearing",
                problem ?: if (saved) "Golden Sound is on. Switch it off and on while music plays to hear the difference."
                else "Listen to 12 short tones, six in each ear. It takes about two minutes. Put both buds in, pause your music, and go somewhere quiet.",
            ) {
                Button({
                    levels.clear()
                    problem = null
                    saved = false
                    stop = HearingLevels.START
                    step = 0
                    onCommand(BudsCommand.HearingTest(true))
                }) { Text(if (saved || problem != null) "Test again" else "Start hearing test") }
            }
            return@Page
        }

        LinearProgressIndicator(progress = { (step + 1) / (2f * TONES) }, modifier = Modifier.fillMaxWidth())
        Guide(
            Icons.Rounded.Hearing,
            "${side.label.substringBefore(' ')} ear, tone ${step % TONES + 1} of $TONES",
            if (stop >= HearingLevels.LOUD) "Careful, this is loud. Stop if it's uncomfortable."
            else "Move the slider down until the tone only just disappears.",
        ) {}
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton({ stop-- }, enabled = stop > 0) { Icon(Icons.Rounded.Remove, "Quieter") }
            Slider(
                value = stop.toFloat(),
                onValueChange = { stop = it.roundToInt() },
                modifier = Modifier.weight(1f).semantics { contentDescription = "Tone loudness" },
                valueRange = 0f..HearingLevels.stops.lastIndex.toFloat(),
                steps = HearingLevels.stops.size - 2,
            )
            IconButton({ stop++ }, enabled = stop < HearingLevels.stops.lastIndex) { Icon(Icons.Rounded.Add, "Louder") }
        }
        Spacer(Modifier.height(24.dp))
        Button(
            {
                levels += HearingLevels.nearest(HearingLevels.stops[stop])
                if (step < 2 * TONES - 1) {
                    stop = HearingLevels.START
                    step++
                } else {
                    end(null)
                    saved = true
                    val date = SimpleDateFormat("yyyy/MM/dd HH:mm", Locale.US).format(Date())
                    onCommand(BudsCommand.SaveHearing(Random.nextInt(1, Int.MAX_VALUE), date, levels.toList()))
                }
            },
            Modifier.fillMaxWidth().heightIn(min = 56.dp),
        ) { Text(if (step < 2 * TONES - 1) "Next" else "Finish") }
    }
}

/** Tells the buds to stop a test if the page closes while it's running. */
@Composable
private fun StopWhenLeaving(running: () -> Boolean, stop: () -> Unit) {
    val isRunning by rememberUpdatedState(running)
    val onStop by rememberUpdatedState(stop)
    DisposableEffect(Unit) { onDispose { if (isRunning()) onStop() } }
}
