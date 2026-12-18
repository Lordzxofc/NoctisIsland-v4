package com.lord.noctisisland.core

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable

data class InstalledAppItem(
    val packageName: String,
    val label: String,
    val icon: Drawable? = null
)

object AppClassifier {
    private val defaultVideoPackages = setOf(
        "com.google.android.youtube",
        "app.revanced.android.youtube",
        "com.netflix.ninja",
        "com.netflix.mediaclient",
        "com.amazon.avod.thirdpartyclient",
        "com.disney.disneyplus",
        "com.globo.globotv",
        "com.hbo.hbonow",
        "com.wbd.stream",
        "com.crunchyroll.crunchyroid",
        "tv.twitch.android.app",
        "com.zhiliaoapp.musically",
        "com.ss.android.ugc.trill",
        "com.instagram.android",
        "org.videolan.vlc",
        "com.mxtech.videoplayer.ad",
        "com.mxtech.videoplayer.pro",
        "com.miui.videoplayer"
    )

    private val defaultMusicPackages = setOf(
        "com.spotify.music",
        "com.google.android.apps.youtube.music",
        "app.revanced.android.apps.youtube.music",
        "com.apple.android.music",
        "deezer.android.app",
        "com.aspiro.tidal",
        "com.soundcloud.android",
        "com.amazon.mp3",
        "com.miui.player"
    )

    fun isVideoPackage(pkg: String): Boolean {
        if (pkg.isBlank()) return false
        if (IslandPrefs.musicOverridePackages.contains(pkg)) return false
        if (IslandPrefs.videoOverridePackages.contains(pkg)) return true
        if (defaultMusicPackages.contains(pkg)) return false
        return defaultVideoPackages.contains(pkg)
    }

    fun isMusicPackage(pkg: String): Boolean {
        if (pkg.isBlank()) return false
        if (IslandPrefs.videoOverridePackages.contains(pkg)) return false
        if (IslandPrefs.musicOverridePackages.contains(pkg)) return true
        return defaultMusicPackages.contains(pkg)
    }

    fun getAppLabel(context: Context, packageName: String): String {
        return try {
            val pm = context.packageManager
            val info = pm.getApplicationInfo(packageName, 0)
            pm.getApplicationLabel(info).toString()
        } catch (_: Exception) {
            packageName.substringAfterLast('.').replaceFirstChar { it.uppercase() }
        }
    }

    fun loadLaunchableApps(context: Context, includeIcons: Boolean = false): List<InstalledAppItem> {
        val pm = context.packageManager
        val intent = Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_LAUNCHER)
        }
        val resolved = try {
            pm.queryIntentActivities(intent, PackageManager.MATCH_DEFAULT_ONLY)
        } catch (_: Exception) {
            emptyList()
        }
        val seen = HashSet<String>()
        val list = ArrayList<InstalledAppItem>(resolved.size)
        for (ri in resolved) {
            val pkg = ri.activityInfo?.packageName ?: continue
            if (pkg == context.packageName || !seen.add(pkg)) continue
            val label = try {
                ri.loadLabel(pm).toString()
            } catch (_: Exception) {
                pkg
            }
            val icon = if (includeIcons) {
                try { ri.loadIcon(pm) } catch (_: Exception) { null }
            } else null
            list.add(InstalledAppItem(pkg, label, icon))
        }
        list.sortBy { it.label.lowercase() }
        return list
    }
}
