package com.lord.noctisisland

import android.app.Application
import com.lord.noctisisland.core.IslandHub
import com.lord.noctisisland.core.IslandPrefs

class NoctisApp : Application() {
    override fun onCreate() {
        super.onCreate()
        IslandPrefs.init(this)
        IslandHub.init(this)
    }
}
