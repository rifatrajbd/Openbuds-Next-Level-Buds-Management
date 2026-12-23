package com.openbuds.app

import android.graphics.Bitmap
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.openbuds.app.bt.CodecAccess
import com.openbuds.app.bt.Connection
import com.openbuds.app.bt.PairedDevice
import com.openbuds.app.core.*
import com.openbuds.app.ui.*
import kotlinx.coroutines.flow.MutableSharedFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.io.File

class ScreensTest {
    @get:Rule val rule = createComposeRule()

    private val model = Catalog.match("realme Buds Air6 Pro")!!
    private val slots = listOf(Side.LEFT, Side.RIGHT).flatMap { s -> Gesture.entries.map { TouchSlot(s, it) } }
    private val full = BudsState(
        left = Battery(85, false), right = Battery(15, false), case = Battery(64, true),
        leftEar = EarState.IN_EAR, rightEar = EarState.IN_EAR,
        noiseMode = NoiseMode.ANC, ancLevel = AncLevel.HIGH, ancLevels = AncLevel.entries.toList(),
        toggles = Toggle.entries.associateWith { it in listOf(Toggle.HI_RES, Toggle.DYNAMIC_BASS, Toggle.DUAL_DEVICE) },
        abilities = Ability.entries.toSet(), eq = 4, bass = listOf(BassBand(0, -5, 5, 3)),
        customEqs = listOf(CustomEq(4, "Custom 1", -6, 6, listOf(62, 250, 1000, 4000, 8000, 16000).map { EqBand(it, 2) })),
        hosts = listOf(HostDevice("A", "Pixel 9", true, true), HostDevice("B", "Laptop", true, false)),
        touch = slots.associateWith { TouchAction.PLAY_PAUSE }, firmware = "1.1.0.75",
    )
    private val sent = mutableListOf<BudsCommand>()

    private fun shot(name: String) {
        rule.waitForIdle()
        val dir = InstrumentationRegistry.getInstrumentation().targetContext.getExternalFilesDir(null)
        val image = rule.onAllNodes(isRoot()).onLast().captureToImage().asAndroidBitmap()
        File(dir, "$name.png").outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private val events = MutableSharedFlow<BudsEvent>(extraBufferCapacity = 8)
    private val opened = mutableListOf<Destination>()

    private fun show(start: BudsState = full, content: @Composable (BudsState, (BudsCommand) -> Unit) -> Unit) = rule.setContent {
        var state by remember { mutableStateOf(start) }
        OpenBudsTheme { content(state) { sent += it; state = state.expecting(it) } }
    }

    private fun home(connection: Connection, start: BudsState) =
        show(start) { state, send -> HomeScreen(connection, state, send, {}, { opened += it }) }

    @Test fun homeControls() {
        home(Connection.Ready(model.name, model), full)
        shot("home")
        rule.onNodeWithText("Low").performScrollTo().performClick()
        rule.onNodeWithText("Transparency").performClick()
        rule.onNodeWithText("Medium").assertDoesNotExist()
        assertEquals(
            listOf(BudsCommand.SetNoise(NoiseMode.ANC, AncLevel.LOW), BudsCommand.SetNoise(NoiseMode.TRANSPARENCY)), sent.toList()
        )
        for (title in listOf("Equaliser", "Dynamic bass", "Golden Sound", "Ear fit test", "Ear calibration", "Dual connection", "Touch controls", "More controls"))
            rule.onNodeWithText(title).performScrollTo().performClick()
        assertEquals(
            listOf(
                Destination.SOUND, Destination.BASS, Destination.GOLDEN_SOUND, Destination.FIT,
                Destination.CALIBRATE, Destination.DEVICES, Destination.TOUCH, Destination.MORE,
            ), opened.toList()
        )
        shot("home_menu")
        rule.onNodeWithText("Find my buds").performScrollTo().performClick()
        rule.onNodeWithText("Play sound").performClick()
        rule.onNodeWithText("Close").performClick()
        assertEquals(listOf(BudsCommand.FindBuds(true), BudsCommand.FindBuds(false)), sent.takeLast(2))
    }

    @Test fun unsupportedControlsAreHidden() {
        home(Connection.Ready("realme Buds Q2", Catalog.match("realme Buds Q2")!!), BudsState(left = Battery(50, false)))
        for (title in listOf("Noise control", "Touch controls", "Golden Sound", "Ear fit test", "Equaliser", "Find my buds"))
            rule.onNodeWithText(title).assertDoesNotExist()
    }

    @Test fun equaliser() {
        show { state, send -> EqualiserScreen(model, state, send, {}) }
        shot("eq")
        rule.onNodeWithText("Bass boost").performClick()
        assertEquals(BudsCommand.SelectEq(1), sent.last())
        rule.onNodeWithText("62 Hz").assertDoesNotExist()
        rule.onNodeWithText("Create your own").performScrollTo().performClick()
        val made = (sent.last() as BudsCommand.SaveEq).eq
        assertEquals("Custom 2", made.name)
        assertEquals(0, made.id)
    }

    @Test fun bass() {
        show { state, send -> BassScreen(state, send, {}) }
        shot("bass")
        rule.onNodeWithContentDescription("Bass").performSemanticsAction(SemanticsActions.SetProgress) { it(5f) }
        rule.onNodeWithText("Use dynamic bass").performClick()
        assertEquals(BudsCommand.SetToggle(Toggle.DYNAMIC_BASS, false), sent.last())
        assertTrue(BudsCommand.SetBass(BassBand(0, -5, 5, 5)) in sent)
    }

    @Test fun fitTest() {
        show { _, send -> FitScreen(events, send, {}) }
        rule.onNodeWithText("Start test").performClick()
        rule.onNodeWithText("Checking the fit").assertIsDisplayed()
        events.tryEmit(BudsEvent.FitResult(Fit.GOOD, Fit.POOR))
        rule.onNodeWithText("Poor seal").performScrollTo().assertIsDisplayed()
        shot("fit")
        assertEquals(listOf<BudsCommand>(BudsCommand.FitTest(true)), sent.toList())
    }

    @Test fun calibration() {
        show { state, send -> CalibrateScreen(state, events, send, {}) }
        shot("calibrate")
        rule.onNodeWithText("Start").performClick()
        events.tryEmit(BudsEvent.CalibrationResult(Calibration.DONE))
        rule.onNodeWithText("All set").assertIsDisplayed()
    }

    @Test fun hearingTestSavesTwelveLevels() {
        show { state, send -> GoldenSoundScreen(state, events, send, {}) }
        shot("golden")
        rule.onNodeWithText("Start hearing test").performScrollTo().performClick()
        repeat(11) {
            if (it == 6) rule.onNodeWithContentDescription("Louder").performScrollTo().performClick()
            rule.mainClock.advanceTimeBy(400)
            if (it == 2) shot("golden_test")
            rule.onNodeWithText("Next").performScrollTo().performClick()
        }
        rule.onNodeWithText("Finish").performScrollTo().performClick()
        val save = sent.filterIsInstance<BudsCommand.SaveHearing>().single()
        assertEquals(12, save.levels.size)
        assertEquals(HearingLevels.nearest(HearingLevels.stops[HearingLevels.START + 1]), save.levels[6])
        assertTrue(sent.indexOf(BudsCommand.HearingTest(false)) in 0 until sent.indexOf(save))
        assertTrue(sent.any { it is BudsCommand.PlayTone && it.side == Side.RIGHT })
    }

    @Test fun hearingTestStopsWhenInterrupted() {
        show { state, send -> GoldenSoundScreen(state, events, send, {}) }
        rule.onNodeWithText("Start hearing test").performScrollTo().performClick()
        rule.waitForIdle()
        events.tryEmit(BudsEvent.HearingInterrupted(Interruption.BUD_REMOVED))
        rule.onNodeWithText("The test stopped").assertIsDisplayed()
        assertEquals(BudsCommand.HearingTest(false), sent.last())
    }

    @Test fun leavingStopsTheTest() {
        var visible by mutableStateOf(true)
        show { state, send -> if (visible) GoldenSoundScreen(state, events, send, {}) }
        rule.onNodeWithText("Start hearing test").performScrollTo().performClick()
        rule.waitForIdle()
        visible = false
        rule.waitForIdle()
        assertEquals(BudsCommand.HearingTest(false), sent.last())
    }

    @Test fun dualConnection() {
        show { state, send -> HostsScreen(state, send, {}) }
        shot("dual")
        rule.onNodeWithText("Disconnect").performClick()
        assertEquals(BudsCommand.ManageHost("B", HostAction.DISCONNECT), sent.last())
    }

    @Test fun moreControls() {
        show { state, send -> MoreScreen(state, send, {}) }
        shot("more")
        rule.onNodeWithText("Game mode").performClick()
        assertEquals(BudsCommand.SetToggle(Toggle.GAME_MODE, true), sent.last())
    }

    @Test fun failedState() {
        home(Connection.Failed(model.name, "x", "Take the buds out of the case, and close realme Link if it's running."), BudsState())
        rule.onNodeWithText("Try again").assertIsDisplayed()
        shot("failed")
    }

    @Test fun touchPicker() {
        rule.setContent { OpenBudsTheme { TouchScreen(model, full.touch, { sent += it }, {}) } }
        shot("touch")
        rule.onAllNodesWithText("Double tap").onFirst().performClick()
        shot("touch_dialog")
        rule.onNodeWithText("Next track").performClick()
        assertEquals(listOf<BudsCommand>(BudsCommand.SetTouch(slots[0], TouchAction.NEXT)), sent)
    }

    @Test fun devices() {
        var adopted: PairedDevice? = null
        val list = listOf("realme Buds Air6 Pro", "realme Buds Air7", "My headset")
            .map { PairedDevice(it, it, Catalog.match(it)) }
        rule.setContent { OpenBudsTheme { PickerScreen(list, {}, { adopted = it }, {}, {}) } }
        shot("devices")
        rule.onNodeWithText("My headset").performClick()
        rule.onNodeWithText("Yes, connect").performClick()
        assertEquals("My headset", adopted?.name)
    }

    @Test fun settings() {
        var about = false
        rule.setContent { OpenBudsTheme { SettingsScreen(true, false, {}, {}, "0.3.0", { about = true }, {}) } }
        rule.onNodeWithText("Allow display over other apps").assertIsDisplayed()
        shot("settings")
        rule.onNodeWithText("About me").performClick()
        assertTrue(about)
    }

    @Test fun about() {
        val opened = mutableListOf<String>()
        rule.setContent { OpenBudsTheme { AboutScreen("0.3.0", { opened += it }, {}) } }
        rule.onNodeWithText("Md Rifat Hossan").assertIsDisplayed()
        rule.onNodeWithText("GitHub").performClick()
        assertEquals(listOf("https://github.com/rifatrajbd"), opened)
        shot("about")
    }

    @Test fun popupAnimatesInAndOut() {
        var open by mutableStateOf(true)
        var gone = false
        rule.mainClock.autoAdvance = false
        rule.setContent { OpenBudsTheme { Popup(open, model.name, model.name, full, { open = false }, { gone = true }) } }
        repeat(8) {
            rule.mainClock.advanceTimeBy(if (it == 0) 100 else 150)
            Thread.sleep(250) // The 3D view draws on its own thread.
            shot("popup_$it")
        }
        rule.mainClock.advanceTimeBy(4000)
        Thread.sleep(400)
        shot("popup")
        rule.onNodeWithContentDescription("Left, 85 percent, In ear").assertIsDisplayed()
        assertEquals(false, gone)
        rule.onNodeWithContentDescription("Close").performClick()
        rule.mainClock.advanceTimeBy(1000)
        assertTrue(gone)
    }

    @Test fun everyPictureBelongsToAModel() {
        for (name in picturedModels) {
            assertEquals(name, Catalog.match(name)!!.name)
            assertTrue(Catalog.match(name)!!.known)
        }
        // A model without its own picture must not borrow another's.
        assertEquals(null, pictureOf("realme Buds Air9"))
        rule.setContent {
            OpenBudsTheme {
                Surface {
                    Column {
                        picturedModels.chunked(4).forEach { row ->
                            Row { row.forEach { ProductArt(it, BudsState(), Modifier.size(96.dp)) } }
                        }
                    }
                }
            }
        }
        rule.mainClock.advanceTimeBy(3000)
        shot("gallery")
    }

    @Test fun setup() {
        var step by mutableStateOf(SetupStep.WELCOME)
        var devices by mutableStateOf(listOf(PairedDevice(model.name, "a", model)))
        var chosen by mutableStateOf<String?>(null)
        rule.mainClock.autoAdvance = false
        rule.setContent {
            OpenBudsTheme {
                SetupScreen(step, chosen, devices, SetupActions("Next", { step = SetupStep.entries[step.ordinal + 1] }, "Skip")) {
                    chosen = it.name
                }
            }
        }
        for (each in SetupStep.entries) {
            Thread.sleep(700)
            rule.mainClock.advanceTimeBy(4000)
            Thread.sleep(400)
            rule.onNodeWithContentDescription("Step ${each.ordinal + 1} of 5").assertIsDisplayed()
            if (each == SetupStep.BUDS) {
                rule.onNodeWithText(model.name).performClick()
                rule.mainClock.advanceTimeBy(4000)
                Thread.sleep(400)
                assertEquals(model.name, chosen)
            }
            shot("setup_${each.ordinal}")
            if (each != SetupStep.DONE) rule.onNodeWithText("Next").performClick()
        }
    }

    @Test fun everyModelIn3D() {
        val names = modelsWithLooks.toList()
        var from by mutableStateOf(0)
        rule.setContent {
            OpenBudsTheme {
                Surface {
                    Column {
                        for (row in names.drop(from).take(6).chunked(2)) Row {
                            for (name in row) key(name) { Buds3D(lookOf(name)!!, Pose(true, true, false), Modifier.size(190.dp)) }
                        }
                    }
                }
            }
        }
        for (page in 0..2) {
            from = page * 6
            repeat(3) { // The shapes, the view and its first frames each arrive in the background.
                rule.waitForIdle()
                Thread.sleep(900)
            }
            shot("models3d_$page")
        }
        assertEquals(null, lookOf("realme Buds Wireless 6"))
    }

    @Test fun music() {
        val options = listOf(
            Codec(Codec.SBC, "SBC", listOf(44_100, 48_000), listOf(16)), Codec(Codec.AAC, "AAC", listOf(44_100), listOf(16)),
            Codec(Codec.LDAC, "LDAC", listOf(44_100, 48_000, 88_200, 96_000), listOf(16, 24, 32)),
        )
        var access by mutableStateOf<CodecAccess>(CodecAccess.NeedsApproval)
        var auto by mutableStateOf(true)
        var approved = false
        val chosen = mutableListOf<CodecChoice>()
        val actions = MusicActions({ approved = true }, {}, { auto = it }, {}, { chosen += it }, {}, {})
        rule.setContent {
            OpenBudsTheme {
                MusicScreen(access, auto, LdacQuality.BEST, full, Song("FLAC, 44.1 kHz", true, true), true, true, actions, { sent += it }, {})
            }
        }
        shot("music_link")
        rule.onNodeWithText("Link my buds").performClick()
        assertTrue(approved)
        access = CodecAccess.Ready(CodecState(CodecChoice(Codec.LDAC, 48_000, 32, LdacQuality.BEST), options))
        rule.onNodeWithText("48 kHz  ·  32-bit  ·  990 kbps").assertIsDisplayed()
        shot("music_auto")
        auto = false
        rule.onNodeWithText("Balanced").performClick()
        rule.onNodeWithText("AAC").performScrollTo().performClick()
        assertEquals(listOf(CodecChoice(Codec.LDAC, 48_000, 32, LdacQuality.BALANCED), CodecChoice(Codec.AAC, 44_100, 16)), chosen)
        shot("music_manual")
    }
}
