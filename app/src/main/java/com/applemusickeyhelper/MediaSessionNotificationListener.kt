package com.applemusickeyhelper

import android.service.notification.NotificationListenerService

/**
 * Dummy NotificationListenerService required to query active MediaSessions via
 * MediaSessionManager.getActiveSessions() for accurate Apple Music playback control and seeking.
 */
class MediaSessionNotificationListener : NotificationListenerService() {

    override fun onListenerDisconnected() {
        super.onListenerDisconnected()
        if (AppHelperUtils.isNotificationListenerEnabled(this)) {
            AppHelperUtils.requestNotificationListenerRebind(this)
        }
    }
}
