package com.openbuds.app

import android.content.Context
import androidx.core.content.edit
import com.openbuds.app.core.LdacQuality

class Settings(context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    var popup: Boolean
        get() = prefs.getBoolean("popup", true)
        set(value) = prefs.edit { putBoolean("popup", value) }

    /** Whether first-run setup has been finished. */
    var setUp: Boolean
        get() = prefs.getBoolean("set_up", false)
        set(value) = prefs.edit { putBoolean("set_up", value) }

    /** Pick the best codec whenever the buds connect. */
    var autoCodec: Boolean
        get() = prefs.getBoolean("auto_codec", false)
        set(value) = prefs.edit { putBoolean("auto_codec", value) }

    var ldac: LdacQuality
        get() = LdacQuality.entries.firstOrNull { it.name == prefs.getString("ldac_quality", null) } ?: LdacQuality.ADAPTIVE
        set(value) = prefs.edit { putString("ldac_quality", value.name) }

    /** Whether Tuned Music may see the buds and set them up for its music. */
    var tuned: Boolean
        get() = prefs.getBoolean("tuned", true)
        set(value) = prefs.edit { putBoolean("tuned", value) }

    /** What to put back on these buds when the music stops. */
    fun beforeMusic(address: String) = prefs.getString("before_$address", null)
    fun setBeforeMusic(address: String, value: String?) = prefs.edit { putString("before_$address", value) }

    /** Address of the buds used last. */
    var lastBuds: String?
        get() = prefs.getString("last", null)
        set(value) = prefs.edit { putString("last", value) }

    /** Renamed buds the user told us to treat as realme. */
    var adopted: Set<String>
        get() = prefs.getStringSet("adopted", emptySet())!!.toSet()
        set(value) = prefs.edit { putStringSet("adopted", value) }
}
