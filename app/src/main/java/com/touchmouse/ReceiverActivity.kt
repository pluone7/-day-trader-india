package com.touchmouse

import android.annotation.SuppressLint
import android.app.Activity
import android.content.ComponentName
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

@SuppressLint("SetTextI18n")
class ReceiverActivity : Activity() {
    private lateinit var state: TextView
    private lateinit var pin: TextView
    private lateinit var ips: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val col = Ui.column(this)
        col.addView(Ui.text(this, "Receiver", 24f, "#FFFFFF"))
        col.addView(Ui.gap(this, 4f))
        col.addView(Ui.text(this,
            "For Bluetooth mode you don't need this screen: just pair the phones in Bluetooth settings.\n\n" +
            "For Wi-Fi mode, turn on the TouchMouse receiver below, then connect from the touchpad phone.", 14f))
        col.addView(Ui.gap(this, 16f))

        state = Ui.text(this, "", 16f, "#E0B060")
        col.addView(state)
        col.addView(Ui.gap(this, 8f))
        col.addView(Ui.button(this, "Turn on the receiver (Accessibility)", Ui.ACCENT) {
            try { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) } catch (_: Exception) { }
        }, LinearLayout.LayoutParams(-1, Ui.dp(this, 56f)))
        col.addView(Ui.gap(this, 6f))
        col.addView(Ui.text(this,
            "In Accessibility, open Installed apps (or Downloaded apps), tap TouchMouse receiver and switch it on.\n\n" +
            "If the switch is greyed out or says \"Restricted setting\" (Android 13 and newer), tap the button below, " +
            "then tap ⋮ at the top right and choose \"Allow restricted settings\", and try the switch again.", 13f, "#8A9BB0"))
        col.addView(Ui.gap(this, 6f))
        col.addView(Ui.button(this, "Open TouchMouse app info") {
            try {
                startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
            } catch (_: Exception) { }
        }, LinearLayout.LayoutParams(-1, Ui.dp(this, 50f)))
        col.addView(Ui.gap(this, 20f))

        col.addView(android.widget.CheckBox(this).apply {
            text = "Next Reel or Short when a video ends (Instagram and YouTube)"
            setTextColor(Color.parseColor("#FFFFFF")); textSize = 15f
            isChecked = Prefs.bool(this@ReceiverActivity, "auto_end")
            setOnCheckedChangeListener { _, c -> Prefs.putBool(this@ReceiverActivity, "auto_end", c) }
        })
        col.addView(Ui.text(this,
            "Works while the receiver is on, even without the touchpad phone. It notices the end when the video's progress bar " +
            "finishes or when the video loops back to its start (Android 11 and newer).", 13f, "#8A9BB0"))
        col.addView(Ui.gap(this, 20f))

        col.addView(Ui.text(this, "PIN to type on the touchpad phone", 14f))
        pin = Ui.text(this, "", 40f, "#FFFFFF")
        col.addView(pin)
        col.addView(Ui.button(this, "Make a new PIN") { Prefs.newPin(this); refresh() },
            LinearLayout.LayoutParams(-1, Ui.dp(this, 48f)))
        col.addView(Ui.gap(this, 20f))

        col.addView(Ui.text(this, "This phone's address (only if the touchpad phone doesn't find it by itself)", 14f))
        ips = Ui.text(this, "", 18f, "#FFFFFF")
        col.addView(ips)
        col.addView(Ui.gap(this, 20f))
        col.addView(Ui.text(this,
            "While the receiver is on, a cursor arrow shows on this screen. To stop, switch TouchMouse receiver off in Accessibility.",
            13f, "#8A9BB0"))

        setContentView(ScrollView(this).apply { addView(col); setBackgroundColor(Color.parseColor(Ui.BG)) })
    }

    override fun onResume() { super.onResume(); refresh() }

    private fun serviceEnabled(): Boolean {
        val on = Settings.Secure.getString(contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: return false
        val me = ComponentName(this, MouseAccessibilityService::class.java)
        return on.split(':').any {
            ComponentName.unflattenFromString(it)?.let { c -> c == me } ?: false
        }
    }

    private fun refresh() {
        val on = serviceEnabled() || MouseAccessibilityService.running
        state.text = if (on) "Receiver is ON. Waiting for the touchpad phone." else "Receiver is OFF."
        state.setTextColor(Color.parseColor(if (on) "#6FD08C" else "#E0B060"))
        pin.text = Prefs.pin(this)
        val list = NetUtil.localIPv4()
        ips.text = if (list.isEmpty()) "No network. Join Wi-Fi or turn on a hotspot." else list.joinToString("\n")
        if (Build.VERSION.SDK_INT < 26) state.text = "This phone's Android is too old for the receiver."
    }
}
