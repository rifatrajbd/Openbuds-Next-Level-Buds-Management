package com.openbuds.app.bt

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.os.IBinder
import com.openbuds.app.Settings
import com.openbuds.app.app
import com.openbuds.app.core.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

/** Works with a partner music app, for now Tuned: tells it about the buds, and sets them up for its music. */
@OptIn(FlowPreview::class)
class MusicLink(
    private val context: Context, private val buds: BudsRepository, private val codec: CodecControl, private val settings: Settings,
) {
    private val scope = MainScope()
    private val _song = MutableStateFlow<Song?>(null)
    val song = _song.asStateFlow()
    private var stopping: Job? = null
    private var player: IBinder? = null
    private val playerDied = IBinder.DeathRecipient { scope.launch { stop(0) } }

    init {
        scope.launch {
            // Only what the partner is told, and not in bursts: each notice makes it ask again.
            combine(buds.connection, buds.state, codec.access) { connection, state, codec ->
                listOf(connection, state.left?.level, state.right?.level, state.case?.level, state.noiseMode, codec)
            }.distinctUntilChanged().conflate().collect {
                context.contentResolver.notifyChange(URI, null)
                delay(300)
            }
        }
        scope.launch {
            // Settling first gives freshly connected buds time to report their settings.
            combine(buds.connection, buds.state, _song) { connection, state, song -> Triple(connection, state, song) }
                .debounce(1500).collect { (connection, state, song) ->
                    val ready = connection as? Connection.Ready ?: return@collect
                    val address = buds.address ?: return@collect
                    val before = settings.beforeMusic(address)?.let(Before::parse)
                    val flat = if (ready.model.eqPresets.isEmpty()) null else 0
                    val step = musicStep(state, flat, song, before)
                    if (step.before != before) settings.setBeforeMusic(address, step.before?.toString())
                    step.commands.forEach(buds::send)
                }
        }
    }

    /** Safe from any thread. */
    fun playing(song: Song, from: IBinder?) {
        scope.launch {
            if (from != null && from != player) {
                runCatching { player?.unlinkToDeath(playerDied, 0) } // Throws if that app has already gone.
                player = from
                // If the music app is killed it can't say goodbye.
                runCatching { from.linkToDeath(playerDied, 0) }.onFailure { player = null }
            }
            if (song.playing) {
                stopping?.cancel()
                _song.value = song
            } else stop(PAUSE_MS)
        }
    }

    private fun stop(after: Long) {
        stopping?.cancel()
        stopping = scope.launch {
            delay(after)
            _song.value = null
        }
    }

    fun forget() = stop(0)

    fun status() = Bundle().apply {
        val ready = buds.connection.value as? Connection.Ready
        putBoolean("connected", ready != null)
        if (ready == null) return@apply
        val state = buds.state.value
        putString("name", ready.name)
        putString("model", ready.model.name)
        fun battery(key: String, battery: Battery?) = battery?.let { putInt(key, it.level) }
        battery("left", state.left)
        battery("right", state.right)
        battery("case", state.case)
        state.noiseMode?.let { putString("noise", it.name) }
        (codec.access.value as? CodecAccess.Ready)?.state?.let {
            putString("codec", it.codec?.name)
            putInt("rate", it.current.rate)
            putInt("bits", it.current.bits)
            it.current.ldac?.kbps?.let { kbps -> putInt("kbps", kbps) }
        }
    }

    companion object {
        const val PAUSE_MS = 20_000L
        val URI: Uri = Uri.parse("content://com.openbuds.app.music")
        val PARTNERS = setOf("com.tunedplus.music", "com.tunedplus.music.debug")
    }
}

/** The door [MusicLink]'s partner knocks on. Only answers known music apps, and only if the user allows it. */
class MusicProvider : ContentProvider() {
    override fun onCreate() = true

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
        val app = context!!.app
        if (callingPackage !in MusicLink.PARTNERS) throw SecurityException("Unknown app")
        if (!app.settings.tuned) return null
        when (method) {
            "status" -> Unit
            "playing" -> app.music.playing(
                Song(extras?.getString("format")?.take(40), extras?.getBoolean("playing") == true, extras?.getBoolean("eq") == true),
                extras?.getBinder("token"),
            )
            "noise" -> NoiseMode.entries.firstOrNull { it.name == arg }?.let { app.buds.sendFromAnywhere(BudsCommand.SetNoise(it)) }
            else -> return null
        }
        return app.music.status()
    }

    override fun query(uri: Uri, p: Array<String>?, s: String?, a: Array<String>?, o: String?) = null
    override fun getType(uri: Uri) = null
    override fun insert(uri: Uri, values: ContentValues?) = null
    override fun delete(uri: Uri, s: String?, a: Array<String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, s: String?, a: Array<String>?) = 0
}
