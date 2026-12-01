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

class BatchActivity : Activity() {
    private lateinit var store: Store
    private lateinit var status: TextView
    private lateinit var logView: TextView
    private lateinit var msg: EditText
    private lateinit var batch: EditText
    private lateinit var cc: EditText
    private lateinit var imgStatus: TextView
    private lateinit var blockBtn: Button
    private lateinit var gapSwitch: Switch

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        store = Store(this)
        val pad = (16 * resources.displayMetrics.density).toInt()
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(pad, pad, pad, pad) }

        root.addView(TextView(this).apply { text = "WhatsApp message / image caption (sent to the next contacts in your list):" })
        msg = EditText(this).apply {
            setText(store.waMsg)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            minLines = 4; gravity = Gravity.TOP
        }
        root.addView(msg)
        imgStatus = TextView(this)
        root.addView(imgStatus)
        root.addView(button("Attach image") {
            save()
            startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE); type = "image/*"
            }, 7)
        })
        root.addView(button("Remove image") {
            File(store.waImage).delete(); store.waImage = ""; refresh()
        })
        root.addView(TextView(this).apply { text = "Contacts per batch:" })
        batch = EditText(this).apply { inputType = InputType.TYPE_CLASS_NUMBER; setText(store.waBatch.toString()) }
        root.addView(batch)
        root.addView(TextView(this).apply { text = "Default country code (for numbers saved without +):" })
        cc = EditText(this).apply { inputType = InputType.TYPE_CLASS_NUMBER; setText(store.countryCode) }
        root.addView(cc)
        gapSwitch = Switch(this).apply {
            text = "Wait a random 10-50 s between contacts (safer)"; isChecked = store.waGap
            setOnCheckedChangeListener { _, on -> store.waGap = on }
        }
        root.addView(gapSwitch)

        root.addView(button("1. Allow contacts") { requestPermissions(arrayOf(Manifest.permission.READ_CONTACTS), 2) })
        root.addView(button("2. Turn on 'AutoText WhatsApp Batch' accessibility") {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        })
        blockBtn = button("Blocklist (contacts never sent to)") { startActivity(Intent(this, BlocklistActivity::class.java)) }
        root.addView(blockBtn)
        root.addView(button("Send next batch") { start() })
        root.addView(button("Stop") { WaBatchService.instance?.stopBatch() })
        root.addView(button("Choose starting contact") { startActivity(Intent(this, StartPointActivity::class.java)) })
        root.addView(button("Reset bookmark to first contact") {
            store.waCursor = 0; refresh()
        })
        status = TextView(this).apply { setPadding(0, pad, 0, pad) }
        root.addView(status)
        logView = TextView(this)
        root.addView(logView)
        setContentView(ScrollView(this).apply { addView(root) })
    }

    override fun onActivityResult(req: Int, res: Int, data: Intent?) {
        super.onActivityResult(req, res, data)
        if (req != 7 || res != RESULT_OK) return
        val uri = data?.data ?: return
        try {
            val mime = contentResolver.getType(uri) ?: "image/jpeg"
            val ext = when { mime.contains("png") -> "png"; mime.contains("webp") -> "webp"; else -> "jpg" }
            val dir = File(filesDir, "shared").apply { mkdirs() }
            dir.listFiles()?.forEach { it.delete() }
            val f = File(dir, "wa_image.$ext")
            contentResolver.openInputStream(uri)!!.use { i -> f.outputStream().use { o -> i.copyTo(o) } }
            store.waImage = f.absolutePath; store.waImageMime = mime
        } catch (e: Exception) {
            Toast.makeText(this, "Could not read image: ${e.message}", Toast.LENGTH_LONG).show()
        }
        refresh()
    }

    private fun button(t: String, f: () -> Unit) = Button(this).apply { text = t; setOnClickListener { f() } }

    private fun save() {
        store.waMsg = msg.text.toString()
        store.waBatch = batch.text.toString().toIntOrNull() ?: 5
        store.countryCode = cc.text.toString()
    }

    private fun start() {
        save()
        val svc = WaBatchService.instance
        when {
            checkSelfPermission(Manifest.permission.READ_CONTACTS) != android.content.pm.PackageManager.PERMISSION_GRANTED ->
                Toast.makeText(this, "Allow contacts first", Toast.LENGTH_LONG).show()
            svc == null -> Toast.makeText(this, "Turn on the accessibility service first", Toast.LENGTH_LONG).show()
            store.waMsg.isBlank() && store.waImage.isEmpty() -> Toast.makeText(this, "Type a message or attach an image first", Toast.LENGTH_LONG).show()
            else -> {
                Toast.makeText(this, "Starting - keep the phone unlocked", Toast.LENGTH_LONG).show()
                svc.startBatch()
            }
        }
    }

    override fun onResume() { super.onResume(); refresh() }
    override fun onPause() { super.onPause(); save() }

    private fun refresh() {
        val list = ContactsRepo.loadAllowed(this)
        val next = if (list.isEmpty()) "no contacts loaded"
        else {
            val from = store.waCursor % list.size
            val n = minOf(store.waBatch, list.size)
            "next: " + (0 until n).joinToString(", ") { list[(from + it) % list.size].name.ifBlank { "?" } }
        }
        blockBtn.text = "Blocklist (${store.blocked.size} blocked)"
        imgStatus.text = if (store.waImage.isNotEmpty()) "Image attached (message is used as its caption)" else "No image attached"
        status.text = "Accessibility service: " + (if (WaBatchService.instance != null) "ON" else "OFF") +
                "\nContacts: ${list.size}  |  bookmark at ${store.waCursor + 1}\n$next\n\nRecent activity:"
        logView.text = store.logText().ifEmpty { "(none yet)" }
    }
}
