package com.openbuds.app

import android.app.Application
import android.content.Context
import com.openbuds.app.bt.BudsRepository
import com.openbuds.app.bt.CodecControl
import com.openbuds.app.bt.MusicLink

class App : Application() {
    val settings by lazy { Settings(this) }
    val buds by lazy { BudsRepository(this, settings) }
    val codec by lazy { CodecControl(this, buds, settings) }
    val music by lazy { MusicLink(this, buds, codec, settings) }
}

val Context.app get() = applicationContext as App
