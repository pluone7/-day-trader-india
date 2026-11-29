package com.autotext

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.view.Gravity
import android.widget.*
import java.io.File

class AutoReplyActivity : Activity() {
    private lateinit var store: Store
    private lateinit var msg: EditText
    private lateinit var status: TextView
    private lateinit var imgStatus: TextView
    private lateinit var logView: TextView

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        store = Store(this)
        val pad = (16 * resources.displayMetrics.density).toInt()
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(pad, pad, pad, pad) }

        root.addView(TextView(this).apply { text = "WhatsApp auto-reply (once per person per day):" })
        msg = EditText(this).apply {
            setText(store.arMsg)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            minLines = 4; gravity = Gravity.TOP
        }
        root.addView(msg)
        imgStatus = TextView(this)
        root.addView(imgStatus)
        root.addView(btn("Attach image") {
            save()
            startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE); type = "image/*"
            }, 8)
        })
        root.addView(btn("Remove image") { File(store.arImage).delete(); store.arImage = ""; refresh() })

        root.addView(Switch(this).apply {
            text = "Reply on phone calls (incoming, outgoing, missed)"; isChecked = store.arCalls
            setOnCheckedChangeListener { _, on ->
                if (on && !store.enabled) store.lastCheck = System.currentTimeMillis()
                store.arCalls = on; refresh()
            }
        })
        root.addView(Switch(this).apply {
            text = "Reply to WhatsApp messages (not groups)"; isChecked = store.arMsgs
            setOnCheckedChangeListener { _, on -> store.arMsgs = on; refresh() }
        })

        root.addView(btn("1. Allow contacts + call log + phone") {
            requestPermissions(arrayOf(Manifest.permission.READ_CONTACTS, Manifest.permission.READ_CALL_LOG, Manifest.permission.READ_PHONE_STATE), 3)
        })
        root.addView(btn("2. Turn on accessibility (AutoText WhatsApp Batch)") {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        })
        root.addView(btn("3. Allow notification access (for WhatsApp messages)") {
            startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        })
        status = TextView(this).apply { setPadding(0, pad, 0, pad) }
        root.addView(status)
        logView = TextView(this)
        root.addView(logView)
        setContentView(ScrollView(this).apply { addView(root) })
    }

    private fun btn(t: String, f: () -> Unit) = Button(this).apply { text = t; setOnClickListener { f() } }

    private fun save() { store.arMsg = msg.text.toString() }

    override fun onActivityResult(req: Int, res: Int, data: Intent?) {
        super.onActivityResult(req, res, data)
        if (req != 8 || res != RESULT_OK) return
        val uri = data?.data ?: return
        try {
            val mime = contentResolver.getType(uri) ?: "image/jpeg"
            val ext = when { mime.contains("png") -> "png"; mime.contains("webp") -> "webp"; else -> "jpg" }
            val dir = File(filesDir, "autoreply").apply { mkdirs() }
            dir.listFiles()?.forEach { it.delete() }
            val f = File(dir, "ar_image.$ext")
            contentResolver.openInputStream(uri)!!.use { i -> f.outputStream().use { o -> i.copyTo(o) } }
            store.arImage = f.absolutePath; store.arImageMime = mime
        } catch (e: Exception) {
            Toast.makeText(this, "Could not read image: ${e.message}", Toast.LENGTH_LONG).show()
        }
        refresh()
    }

    override fun onResume() { super.onResume(); refresh() }
    override fun onPause() { super.onPause(); save() }

    private fun refresh() {
        imgStatus.text = if (store.arImage.isNotEmpty()) "Image attached (message is its caption)" else "No image attached"
        val nl = android.provider.Settings.Secure.getString(contentResolver, "enabled_notification_listeners") ?: ""
        status.text = "Accessibility: " + (if (WaBatchService.instance != null) "ON" else "OFF") +
                "\nNotification access: " + (if (nl.contains(packageName)) "ON" else "OFF") +
                "\nCalls: " + (if (store.arCalls) "ON" else "OFF") + "  |  Messages: " + (if (store.arMsgs) "ON" else "OFF") +
                "\n(Blocklist from the batch screen also applies here.)\n\nRecent activity:"
        logView.text = store.logText().ifEmpty { "(none yet)" }
    }
}
