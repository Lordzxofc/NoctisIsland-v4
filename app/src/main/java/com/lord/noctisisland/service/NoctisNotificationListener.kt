package com.lord.noctisisland.service

import android.app.Notification
import android.app.RemoteInput
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.os.Bundle
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.lord.noctisisland.core.AppClassifier
import com.lord.noctisisland.core.DownloadState
import com.lord.noctisisland.core.IslandHub
import com.lord.noctisisland.core.IslandPrefs
import com.lord.noctisisland.core.NotificationState

class NoctisNotificationListener : NotificationListenerService() {
    companion object {
        @Volatile
        var instance: NoctisNotificationListener? = null
    }

    private var activeDownloadKey: String? = null

    override fun onListenerConnected() {
        super.onListenerConnected()
        instance = this
        IslandHub.setNotificationListenerConnected(true)
        IslandHub.serviceBridge?.refreshMediaState()
    }

    override fun onListenerDisconnected() {
        super.onListenerDisconnected()
        if (instance === this) instance = null
        IslandHub.setNotificationListenerConnected(false)
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn == null) return
        val pkg = sbn.packageName ?: return
        if (pkg == packageName) return
        val notif = sbn.notification ?: return
        val extras = notif.extras ?: return

        // Ignora resumos de grupo e controles de mídia (já tratados pelo MediaSessionManager)
        if ((notif.flags and Notification.FLAG_GROUP_SUMMARY) != 0) return
        if (notif.category == Notification.CATEGORY_TRANSPORT || extras.containsKey(Notification.EXTRA_MEDIA_SESSION)) {
            IslandHub.serviceBridge?.refreshMediaState()
            return
        }

        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
        val text = (extras.getCharSequence(Notification.EXTRA_BIG_TEXT)
            ?: extras.getCharSequence(Notification.EXTRA_TEXT))?.toString()?.trim().orEmpty()

        // Progresso de download
        val progMax = extras.getInt(Notification.EXTRA_PROGRESS_MAX, 0)
        val prog = extras.getInt(Notification.EXTRA_PROGRESS, 0)
        val indet = extras.getBoolean(Notification.EXTRA_PROGRESS_INDETERMINATE, false)
        val isProgress = (progMax > 0 && prog >= 0) || (indet && (notif.flags and Notification.FLAG_ONGOING_EVENT) != 0 &&
            (title.contains("baixando", true) || title.contains("download", true) ||
                text.contains("baixando", true) || text.contains("download", true)))

        if (isProgress && IslandPrefs.downloadProgressEnabled) {
            val done = !indet && progMax > 0 && prog >= progMax
            activeDownloadKey = if (done) null else sbn.key
            IslandHub.updateDownload(
                DownloadState(
                    key = sbn.key,
                    packageName = pkg,
                    title = title.ifBlank { AppClassifier.getAppLabel(this, pkg) },
                    progress = prog.coerceAtLeast(0),
                    max = progMax.coerceAtLeast(1),
                    indeterminate = indet,
                    isComplete = done,
                    updatedAtMs = System.currentTimeMillis()
                )
            )
            return
        }

        // Ignora eventos persistentes comuns (ex.: clima fixo, VPN)
        if ((notif.flags and Notification.FLAG_ONGOING_EVENT) != 0) return
        if (IslandPrefs.hiddenPackages.contains(pkg)) return
        if (title.isBlank() && text.isBlank()) return

        val replyAction = findReplyAction(notif)
        val iconBmp = extractSmallBitmap(notif, pkg)
        val appLabel = AppClassifier.getAppLabel(this, pkg)

        IslandHub.pushNotification(
            NotificationState(
                key = sbn.key,
                packageName = pkg,
                appLabel = appLabel,
                title = title.ifBlank { appLabel },
                text = text,
                timestampMs = sbn.postTime,
                iconBitmap = iconBmp,
                canReply = replyAction != null,
                replyAction = replyAction,
                contentIntent = notif.contentIntent
            )
        )
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        if (sbn == null) return
        if (sbn.key == activeDownloadKey) {
            activeDownloadKey = null
            IslandHub.updateDownload(null)
        }
    }

    fun sendReply(replyText: String) {
        val notif = IslandHub.currentSnapshot().notification ?: return
        val action = notif.replyAction ?: return
        val remoteInputs = action.remoteInputs ?: return
        if (remoteInputs.isEmpty()) return
        try {
            val intent = Intent()
            val bundle = Bundle()
            for (ri in remoteInputs) {
                bundle.putCharSequence(ri.resultKey, replyText)
            }
            RemoteInput.addResultsToIntent(remoteInputs, intent, bundle)
            action.actionIntent.send(this, 0, intent)
        } catch (_: Exception) {
        }
    }

    private fun findReplyAction(notif: Notification): Notification.Action? {
        val actions = notif.actions ?: return null
        return actions.firstOrNull { action ->
            action.remoteInputs?.isNotEmpty() == true && action.actionIntent != null
        }
    }

    private fun extractSmallBitmap(notif: Notification, pkg: String): Bitmap? {
        return try {
            val drawable = (notif.getLargeIcon()?.loadDrawable(this)
                ?: notif.smallIcon?.loadDrawable(this)
                ?: packageManager.getApplicationIcon(pkg)).mutate()
            if (drawable is BitmapDrawable && drawable.bitmap != null && !drawable.bitmap.isRecycled) {
                Bitmap.createScaledBitmap(drawable.bitmap, 72, 72, true)
            } else {
                val bmp = Bitmap.createBitmap(72, 72, Bitmap.Config.ARGB_8888)
                val canvas = Canvas(bmp)
                drawable.setBounds(0, 0, 72, 72)
                drawable.draw(canvas)
                bmp
            }
        } catch (_: Exception) {
            null
        }
    }
}
