package com.autotext

import android.app.Notification
import android.app.RemoteInput
import android.content.Intent
import android.os.Bundle
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

/** Replies to incoming one-to-one WhatsApp messages (once per contact per day). */
class WaNotificationListener : NotificationListenerService() {
    override fun onNotificationPosted(sbn: StatusBarNotification) {
        val s = Store(this)
        if (!s.arMsgs) return
        if (sbn.packageName != "com.whatsapp" && sbn.packageName != "com.whatsapp.w4b") return
        val n = sbn.notification
        if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0) return
        val ex = n.extras
        if (ex.getBoolean("android.isGroupConversation")) return
        val title = ex.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim() ?: return
        if (title.isEmpty() || title == "WhatsApp" || title.contains(" @ ") ||
            Regex(".*\\d+ (new )?messages.*").matches(title)) return

        val number = ContactsRepo.load(this).firstOrNull { it.name.equals(title, true) }?.number
            ?: title.takeIf { t -> t.count { it.isDigit() } >= 7 && t.all { it.isDigit() || it in "+ -()" } }
            ?: return
        if (!WaBatchService.canAutoReply(s, number)) return

        // Text only: answer straight from the notification, works even with the screen locked.
        if (s.arImage.isEmpty() && s.arMsg.isNotBlank()) {
            val act = n.actions?.firstOrNull { it.remoteInputs?.isNotEmpty() == true }
            if (act != null) {
                try {
                    val intent = Intent()
                    val b = Bundle().apply { putCharSequence(act.remoteInputs[0].resultKey, s.arMsg) }
                    RemoteInput.addResultsToIntent(act.remoteInputs, intent, b)
                    act.actionIntent.send(this, 0, intent)
                    s.markArSent(number)
                    s.log("Auto-reply sent to $title")
                    return
                } catch (e: Exception) { /* fall back to opening the chat */ }
            }
        }
        val svc = WaBatchService.instance
        if (svc == null) s.log("Auto-reply needs the accessibility service ON") else svc.autoReply(number)
    }
}
