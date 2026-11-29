package com.autotext

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.net.Uri
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.core.content.FileProvider
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import kotlin.random.Random

/**
 * Drives WhatsApp for the batch send and for auto-replies. Accessibility services may start
 * activities from the background, so this keeps working after the app screen is closed.
 */
class WaBatchService : AccessibilityService() {
    companion object {
        @Volatile var instance: WaBatchService? = null
        val running: Boolean get() = instance?.job?.isActive == true
        private val PACKAGES = listOf("com.whatsapp", "com.whatsapp.w4b")

        fun canAutoReply(s: Store, number: String): Boolean =
            ContactsRepo.key(number) !in s.blocked && !s.arSentToday(number)
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var job: Job? = null
    private val mutex = Mutex() // only one WhatsApp session on screen at a time
    private val pending = HashSet<String>()

    override fun onServiceConnected() { instance = this }
    override fun onAccessibilityEvent(e: AccessibilityEvent?) {}
    override fun onInterrupt() {}
    override fun onUnbind(intent: Intent?): Boolean {
        job?.cancel(); instance = null
        return super.onUnbind(intent)
    }

    fun startBatch() {
        if (job?.isActive == true) return
        job = scope.launch { mutex.withLock { runBatch() } }
    }

    fun stopBatch() { job?.cancel() }

    /** Send the saved auto-reply (text + optional image) to this number, at most once per day. */
    fun autoReply(number: String) {
        val s = Store(this)
        val k = ContactsRepo.key(number)
        if (!canAutoReply(s, number) || !pending.add(k)) return
        scope.launch {
            try {
                mutex.withLock {
                    val img = s.arImage.takeIf { it.isNotEmpty() && File(it).exists() }?.let { File(it) }
                    if (s.arMsg.isBlank() && img == null) return@withLock
                    val ok = sendTo(number, s.arMsg, img, s.arImageMime, s)
                    if (ok) s.markArSent(number)
                    s.log((if (ok) "Auto-reply sent to " else "Auto-reply FAILED (screen locked / no WhatsApp?) for ") + number)
                    performGlobalAction(GLOBAL_ACTION_HOME)
                }
            } finally { pending.remove(k) }
        }
    }

    private suspend fun runBatch() {
        val s = Store(this)
        val contacts = ContactsRepo.loadAllowed(this)
        if (contacts.isEmpty()) { s.log("Batch: no contacts (grant contacts permission)"); return }
        val n = minOf(s.waBatch, contacts.size)
        val img = s.waImage.takeIf { it.isNotEmpty() && File(it).exists() }?.let { File(it) }
        s.log("Batch started: next $n contacts")
        try {
            for (i in 0 until n) {
                val idx = s.waCursor % contacts.size
                val c = contacts[idx]
                val ok = sendTo(c.number, s.waMsg, img, s.waImageMime, s)
                s.waCursor = (idx + 1) % contacts.size
                s.log((if (ok) "Sent to " else "Skipped (no WhatsApp/failed) ") + c.name.ifBlank { c.number })
                if (i < n - 1) {
                    val gap = Random.nextLong(10_000, 50_001)
                    s.log("Waiting ${gap / 1000}s")
                    delay(gap)
                }
            }
            s.log("Batch finished")
        } catch (e: CancellationException) {
            s.log("Batch stopped")
            throw e
        } finally {
            startActivity(Intent(this, BatchActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    private suspend fun sendTo(raw: String, text: String, img: File?, mime: String, s: Store): Boolean {
        val num = ContactsRepo.normalize(raw, s.countryCode)
        var launched = false
        for (pkg in PACKAGES) {
            try {
                val intent = if (img != null) {
                    // Image + caption straight into this contact's chat.
                    val u = FileProvider.getUriForFile(this, "$packageName.fileprovider", img)
                    Intent(Intent.ACTION_SEND).apply {
                        type = mime
                        putExtra(Intent.EXTRA_STREAM, u)
                        if (text.isNotBlank()) putExtra(Intent.EXTRA_TEXT, text)
                        putExtra("jid", "$num@s.whatsapp.net")
                        clipData = android.content.ClipData.newRawUri("", u)
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                } else {
                    Intent(Intent.ACTION_VIEW, Uri.parse("https://wa.me/$num?text=" + Uri.encode(text)))
                }
                startActivity(intent.setPackage(pkg).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                launched = true; break
            } catch (e: Exception) { /* try next package */ }
        }
        if (!launched) { s.log("WhatsApp not installed"); return false }
        delay(if (img != null) 3000 else 2000)
        val deadline = System.currentTimeMillis() + 15_000
        while (System.currentTimeMillis() < deadline) {
            val btn = findSend()
            if (btn != null) {
                delay(800) // let the chat finish loading
                if (clickNode(btn)) { delay(if (img != null) 4000 else 1500); return true }
            }
            delay(600)
        }
        performGlobalAction(GLOBAL_ACTION_BACK) // closes the "invalid number" dialog / chat
        delay(500)
        if (img != null) { performGlobalAction(GLOBAL_ACTION_BACK); delay(500) }
        return false
    }

    private fun findSend(): AccessibilityNodeInfo? {
        val root = rootInActiveWindow ?: return null
        for (id in listOf("com.whatsapp:id/send", "com.whatsapp.w4b:id/send")) {
            root.findAccessibilityNodeInfosByViewId(id).firstOrNull { it.isEnabled }?.let { return it }
        }
        return root.findAccessibilityNodeInfosByText("Send").firstOrNull { it.isEnabled && it.isClickable }
    }

    private fun clickNode(n: AccessibilityNodeInfo): Boolean {
        var cur: AccessibilityNodeInfo? = n
        while (cur != null) {
            if (cur.isClickable && cur.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true
            cur = cur.parent
        }
        return false
    }
}
