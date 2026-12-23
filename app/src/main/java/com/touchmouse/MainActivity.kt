package com.touchmouse

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.widget.LinearLayout
import android.widget.ScrollView

class MainActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val col = Ui.column(this)
        col.addView(Ui.text(this, "TouchMouse", 26f, "#FFFFFF"))
        col.addView(Ui.gap(this, 4f))
        col.addView(Ui.text(this, "Install this same app on both phones, then pick what this phone does.", 15f))
        col.addView(Ui.gap(this, 20f))

        col.addView(Ui.button(this, "Use this phone as the touchpad", Ui.ACCENT) {
            startActivity(Intent(this, ControllerActivity::class.java))
        }, LinearLayout.LayoutParams(-1, Ui.dp(this, 64f)))
        col.addView(Ui.gap(this, 6f))
        col.addView(Ui.text(this, "Shows a touchpad, mouse buttons and a keyboard here to control the other phone.", 13f, "#8A9BB0"))
        col.addView(Ui.gap(this, 20f))

        col.addView(Ui.button(this, "Let the other phone control this one") {
            startActivity(Intent(this, ReceiverActivity::class.java))
        }, LinearLayout.LayoutParams(-1, Ui.dp(this, 64f)))
        col.addView(Ui.gap(this, 6f))
        col.addView(Ui.text(this, "Only needed for Wi-Fi mode. In Bluetooth mode this phone needs no setup beyond Bluetooth pairing.", 13f, "#8A9BB0"))
        col.addView(Ui.gap(this, 24f))

        col.addView(Ui.text(this,
            "Two ways to connect\n\n" +
            "Bluetooth mouse: the touchpad phone becomes a real Bluetooth mouse and keyboard. " +
            "The other phone shows its own mouse pointer. Works on most phones with Android 9 or newer.\n\n" +
            "Wi-Fi: both phones on the same Wi-Fi or one phone's hotspot. The other phone runs this app's receiver, " +
            "which draws a cursor and does the taps and swipes. Use it if Bluetooth mode doesn't work on your phones.",
            14f))

        setContentView(ScrollView(this).apply { addView(col); setBackgroundColor(android.graphics.Color.parseColor(Ui.BG)) })
    }
}
