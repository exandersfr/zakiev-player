package fr.zakiev.player.service

import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import fr.zakiev.player.ZakievApp

/**
 * Non-exported manifest receiver for notification Stop action and swipe-to-dismiss (`SVC-01`, `P2-9`).
 * Works reliably even after process death without triggering `startForegroundService()`.
 */
class PlaybackStopReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != PlaybackService.ACTION_STOP_BROADCAST) return
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
        runCatching { nm?.cancel(PlaybackService.NOTIFICATION_ID) }
        val app = context.applicationContext as? ZakievApp
        runCatching { app?.playerController?.stopAndClose() }
        PlaybackService.stop(context)
    }
}
