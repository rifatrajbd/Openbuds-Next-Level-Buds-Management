package com.openbuds.app

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings as SystemSettings
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.BluetoothDisabled
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.openbuds.app.bt.BudsService
import com.openbuds.app.bt.CodecAccess
import com.openbuds.app.bt.Connection
import com.openbuds.app.bt.MusicLink
import com.openbuds.app.bt.PairedDevice
import com.openbuds.app.core.BudsModel
import com.openbuds.app.core.BudsState
import com.openbuds.app.ui.*
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { OpenBudsTheme { Root() } }
    }

    override fun onStart() {
        super.onStart()
        visible = true
        reconnect()
    }

    override fun onStop() {
        visible = false
        super.onStop()
    }

    /** Picks up the last buds, or the only supported pair, when the app opens. */
    private fun reconnect() {
        val buds = app.buds
        if (!app.settings.setUp || buds.connection.value != Connection.None) return
        val supported = buds.paired().filter { it.model != null }
        val target = supported.firstOrNull { it.address == app.settings.lastBuds } ?: supported.singleOrNull() ?: return
        BudsService.connect(this, target.address)
    }

    @Composable
    private fun Root() {
        var setUp by remember { mutableStateOf(app.settings.setUp) }
        var allowed by remember { mutableStateOf(app.buds.canUseBluetooth) }
        var bluetoothOn by remember { mutableStateOf(app.buds.bluetoothOn) }
        LifecycleResumeEffect(Unit) {
            allowed = app.buds.canUseBluetooth
            bluetoothOn = app.buds.bluetoothOn
            onPauseOrDispose { }
        }
        var step by rememberSaveable { mutableStateOf(SetupStep.WELCOME) }
        val permissions = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
            val asked = Build.VERSION.SDK_INT >= 31
            allowed = app.buds.canUseBluetooth
            when {
                allowed -> reconnect()
                // Android stops showing the prompt after two refusals.
                asked && !shouldShowRequestPermissionRationale(Manifest.permission.BLUETOOTH_CONNECT) ->
                    startActivity(Intent(SystemSettings.ACTION_APPLICATION_DETAILS_SETTINGS, packageUri()))
            }
        }
        val askPermissions = {
            permissions.launch(
                buildList {
                    if (Build.VERSION.SDK_INT >= 31) add(Manifest.permission.BLUETOOTH_CONNECT)
                    if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
                }.toTypedArray()
            )
        }
        when {
            !setUp -> Setup(step, { step = it }, allowed, bluetoothOn, askPermissions) {
                app.settings.setUp = true
                setUp = true
                reconnect()
            }
            !allowed -> MessageScreen(
                Icons.Rounded.Bluetooth, "Connect to your buds",
                "OpenBuds uses Bluetooth to read battery levels and change settings on your buds. Notifications show the battery while they're connected.",
                "Continue", askPermissions,
            )
            !bluetoothOn -> MessageScreen(
                Icons.Rounded.BluetoothDisabled, "Bluetooth is off", "Turn it on to connect to your buds.", "Open settings",
                ::openBluetooth,
            )
            else -> Screens()
        }
    }

    @Composable
    private fun Setup(
        step: SetupStep, go: (SetupStep) -> Unit,
        allowed: Boolean, bluetoothOn: Boolean, askPermissions: () -> Unit, onDone: () -> Unit,
    ) {
        var devices by remember { mutableStateOf(emptyList<PairedDevice>()) }
        var chosen by rememberSaveable { mutableStateOf<String?>(null) }
        var popupAllowed by remember { mutableStateOf(SystemSettings.canDrawOverlays(this)) }
        LifecycleResumeEffect(allowed, bluetoothOn) {
            devices = if (allowed && bluetoothOn) app.buds.paired().filter { it.model != null } else emptyList()
            if (chosen == null) chosen = devices.singleOrNull()?.address
            popupAllowed = SystemSettings.canDrawOverlays(this@MainActivity)
            onPauseOrDispose { }
        }
        // Move on as soon as Android's own screens have given us what the step asked for.
        LaunchedEffect(step, allowed, bluetoothOn, popupAllowed) {
            if (step == SetupStep.BLUETOOTH && allowed && bluetoothOn) go(SetupStep.BUDS)
            if (step == SetupStep.POPUP && popupAllowed) go(SetupStep.DONE)
        }
        BackHandler(step > SetupStep.WELCOME) {
            go(if (step == SetupStep.BUDS || step == SetupStep.BLUETOOTH) SetupStep.WELCOME else SetupStep.BUDS)
        }
        val device = devices.firstOrNull { it.address == chosen }
        val actions = when (step) {
            SetupStep.WELCOME -> SetupActions("Get started", { go(SetupStep.BLUETOOTH) })
            SetupStep.BLUETOOTH ->
                if (allowed) SetupActions("Turn on Bluetooth", ::openBluetooth) else SetupActions("Continue", askPermissions)
            SetupStep.BUDS -> when {
                device != null -> SetupActions(
                    "Connect", { BudsService.connect(this, device.address); go(SetupStep.POPUP) }, "Pair other buds", ::openBluetooth,
                )
                else -> SetupActions("Open Bluetooth settings", ::openBluetooth, "Skip for now", { go(SetupStep.POPUP) })
            }
            SetupStep.POPUP -> SetupActions("Allow", ::openOverlaySettings, "Not now", { go(SetupStep.DONE) })
            SetupStep.DONE -> SetupActions("Open my buds", onDone)
        }
        SetupScreen(step, device?.name, devices, actions) { chosen = it.address }
    }

    @Composable
    private fun Screens() {
        val buds = app.buds
        val connection by buds.connection.collectAsStateWithLifecycle()
        val state by buds.state.collectAsStateWithLifecycle()
        val access by app.codec.access.collectAsStateWithLifecycle()
        val codec = (access as? CodecAccess.Ready)?.state?.codec?.name
        val snackbar = remember { SnackbarHostState() }
        LaunchedEffect(Unit) { buds.messages.collect { snackbar.showSnackbar(it) } }

        val nav = rememberNavController()
        val back: () -> Unit = { nav.popBackStack("home", false) }
        val open: (Destination) -> Unit = { nav.navigate(it.name) { launchSingleTop = true } }

        /** A page that only makes sense while the buds are connected. */
        @Composable
        fun Connected(content: @Composable (BudsModel) -> Unit) {
            val ready = connection as? Connection.Ready
            if (ready == null) LaunchedEffect(Unit) { back() } else content(ready.model)
        }

        CompositionLocalProvider(LocalSnackbar provides snackbar) {
            NavHost(
                nav, "home",
                enterTransition = { slideInHorizontally { it / 5 } + fadeIn() },
                exitTransition = { slideOutHorizontally { -it / 5 } + fadeOut() },
                popEnterTransition = { slideInHorizontally { -it / 5 } + fadeIn() },
                popExitTransition = { slideOutHorizontally { it / 5 } + fadeOut() },
            ) {
                fun page(destination: Destination, content: @Composable () -> Unit) =
                    composable(destination.name) { content() }

                composable("home") {
                    HomeScreen(connection, state, buds::send, { BudsService.connect(this@MainActivity, it) }, open, codec)
                }
                page(Destination.MUSIC) { Connected { MusicPage(access, state, back) } }
                page(Destination.SOUND) { Connected { EqualiserScreen(it, state, buds::send, back) } }
                page(Destination.BASS) { Connected { BassScreen(state, buds::send, back) } }
                page(Destination.GOLDEN_SOUND) { Connected { GoldenSoundScreen(state, buds.events, buds::send, back) } }
                page(Destination.FIT) { Connected { FitScreen(buds.events, buds::send, back) } }
                page(Destination.CALIBRATE) { Connected { CalibrateScreen(state, buds.events, buds::send, back) } }
                page(Destination.DEVICES) { Connected { HostsScreen(state, buds::send, back) } }
                page(Destination.TOUCH) { Connected { TouchScreen(it, state.touch, buds::send, back) } }
                page(Destination.MORE) { Connected { MoreScreen(state, buds::send, back) } }
                page(Destination.PICKER) { Picker(back) }
                page(Destination.SETTINGS) { SettingsPage({ open(Destination.ABOUT) }, back) }
                page(Destination.ABOUT) { AboutScreen(version, ::openPage) { nav.popBackStack() } }
            }
        }
    }

    @Composable
    private fun MusicPage(access: CodecAccess, state: BudsState, back: () -> Unit) {
        val settings = app.settings
        val song by app.music.song.collectAsStateWithLifecycle()
        var auto by remember { mutableStateOf(settings.autoCodec) }
        var ldac by remember { mutableStateOf(settings.ldac) }
        var tuned by remember { mutableStateOf(settings.tuned) }
        val snackbar = LocalSnackbar.current
        val scope = rememberCoroutineScope()
        val approval = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) {
            if (it.resultCode == RESULT_OK) {
                auto = true
                app.codec.setAuto(true)
                app.codec.refresh()
            }
        }
        LifecycleResumeEffect(Unit) {
            app.codec.refresh()
            onPauseOrDispose { }
        }
        val installed = remember { MusicLink.PARTNERS.firstNotNullOfOrNull(packageManager::getLaunchIntentForPackage) }
        MusicScreen(
            access, auto, ldac, state, song, tuned, installed != null,
            MusicActions(
                onApprove = {
                    app.codec.requestApproval(
                        { approval.launch(IntentSenderRequest.Builder(it).build()) },
                        { scope.launch { snackbar.showSnackbar("Your phone didn't link the buds. Make sure they're connected and try again.") } },
                    )
                },
                onDeveloperOptions = {
                    // Developer options can be hidden, which refuses this screen.
                    runCatching { startActivity(Intent(SystemSettings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)) }
                        .onFailure { startActivity(Intent(SystemSettings.ACTION_SETTINGS)) }
                },
                onAuto = { auto = it; app.codec.setAuto(it) },
                onLdac = { ldac = it; app.codec.setAuto(auto, it) },
                onCodec = app.codec::set,
                onTuned = { tuned = it; settings.tuned = it; if (!it) app.music.forget() },
                onOpenTuned = { if (installed != null) startActivity(installed) else openPage("$TUNED_PAGE/releases/latest") },
            ),
            buds::send, back,
        )
    }

    private val buds get() = app.buds

    @Composable
    private fun Picker(back: () -> Unit) {
        val buds = app.buds
        var devices by remember { mutableStateOf(buds.paired()) }
        LifecycleResumeEffect(Unit) {
            devices = buds.paired()
            onPauseOrDispose { }
        }
        PickerScreen(
            devices,
            onPick = { BudsService.connect(this, it.address); back() },
            onAdopt = { buds.adopt(it.address); BudsService.connect(this, it.address); back() },
            onPair = ::openBluetooth,
            onBack = back,
        )
    }

    @Composable
    private fun SettingsPage(onAbout: () -> Unit, back: () -> Unit) {
        var popup by remember { mutableStateOf(app.settings.popup) }
        var popupAllowed by remember { mutableStateOf(SystemSettings.canDrawOverlays(this)) }
        LifecycleResumeEffect(Unit) {
            popupAllowed = SystemSettings.canDrawOverlays(this@MainActivity)
            onPauseOrDispose { }
        }
        SettingsScreen(
            popup, popupAllowed,
            onPopup = { popup = it; app.settings.popup = it },
            onAllowPopup = ::openOverlaySettings,
            version = version,
            onAbout = onAbout,
            onBack = back,
        )
    }

    private val version get() = packageManager.getPackageInfo(packageName, 0).versionName.orEmpty()

    private fun openPage(url: String) {
        // A phone without a browser has nothing to open it with.
        runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
    }

    private fun packageUri() = Uri.fromParts("package", packageName, null)

    private fun openOverlaySettings() =
        startActivity(Intent(SystemSettings.ACTION_MANAGE_OVERLAY_PERMISSION, packageUri()))

    private fun openBluetooth() = startActivity(Intent(SystemSettings.ACTION_BLUETOOTH_SETTINGS))

    companion object {
        /** True while the app is on screen, when the popup would only get in the way. */
        var visible = false
            private set
    }
}
