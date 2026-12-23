package com.touchmouse

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import java.net.InetAddress

@SuppressLint("MissingPermission", "ClickableViewAccessibility", "SetTextI18n")
class ControllerActivity : Activity() {
    private lateinit var pad: TouchpadView
    private lateinit var shorts: ShortsPadView
    private lateinit var padArea: View
    private lateinit var shortsArea: View
    private lateinit var shortsBtn: Button
    private lateinit var autoBox: CheckBox
    private var shortsOn = false
    private var autoSecs = 15
    private val ui = android.os.Handler(android.os.Looper.getMainLooper())
    private lateinit var status: TextView
    private lateinit var btMode: Button
    private lateinit var wifiMode: Button
    private lateinit var typeBox: EditText
    private var mode = "bt"
    private var transport: Transport? = null
    private var wifi: WifiTransport? = null
    @Volatile private var alive = true
    private var keepAlive: Thread? = null
    private var lastTyped = ""
    private var suppressWatcher = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        mode = Prefs.str(this, "mode", if (Build.VERSION.SDK_INT >= 28) "bt" else "wifi")

        val col = Ui.column(this)
        btMode = Ui.button(this, "Bluetooth") { setMode("bt") }
        wifiMode = Ui.button(this, "Wi-Fi") { setMode("wifi") }
        val connectBtn = Ui.button(this, "Connect", Ui.ACCENT) { connect() }
        col.addView(Ui.row(this, btMode, wifiMode, connectBtn))
        col.addView(Ui.gap(this, 6f))
        status = Ui.text(this, "Not connected. Tap Connect.", 14f, "#E0B060")
        col.addView(status)
        col.addView(Ui.gap(this, 6f))

        val speedLabel = Ui.text(this, "Speed", 13f)
        val seek = SeekBar(this).apply { max = 30; progress = Prefs.int(this@ControllerActivity, "speed", 11) }
        val rev = CheckBox(this).apply {
            text = "Reverse scroll"; setTextColor(Color.parseColor("#C9D4E0")); textSize = 13f
            isChecked = Prefs.bool(this@ControllerActivity, "rev")
        }
        val speedRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(speedLabel)
            addView(seek, LinearLayout.LayoutParams(0, -2, 1f))
            addView(rev)
        }
        col.addView(speedRow)

        pad = TouchpadView(this)
        pad.sensitivity = speedOf(seek.progress)
        pad.reverseScroll = rev.isChecked
        pad.onNoTransport = { status.text = "Not connected yet. Tap Connect first." }
        seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar, p: Int, fromUser: Boolean) {
                pad.sensitivity = speedOf(p); Prefs.putInt(this@ControllerActivity, "speed", p)
            }
            override fun onStartTrackingTouch(s: SeekBar) {}
            override fun onStopTrackingTouch(s: SeekBar) {}
        })
        rev.setOnCheckedChangeListener { _, c -> pad.reverseScroll = c; Prefs.putBool(this, "rev", c) }
        // Touchpad area: pad + mouse buttons
        val padBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        padBox.addView(pad, LinearLayout.LayoutParams(-1, 0, 1f))
        padBox.addView(Ui.gap(this, 8f))
        val left = holdButton("Left", Transport.LEFT)
        val right = holdButton("Right", Transport.RIGHT)
        padBox.addView(Ui.row(this, left, right), LinearLayout.LayoutParams(-1, Ui.dp(this, 58f)))
        padArea = padBox

        // Reels / Shorts area
        shorts = ShortsPadView(this)
        shorts.onReel = { r -> sendReel(r) }
        val shortsBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        shortsBox.addView(shorts, LinearLayout.LayoutParams(-1, 0, 1f))
        shortsBox.addView(Ui.gap(this, 8f))
        shortsBox.addView(Ui.row(this,
            Ui.button(this, "▲ Next", "#5A2E7A") { sendReel(Reel.NEXT) },
            Ui.button(this, "▼ Previous") { sendReel(Reel.PREV) }
        ), LinearLayout.LayoutParams(-1, Ui.dp(this, 58f)))
        shortsBox.addView(Ui.gap(this, 6f))
        shortsBox.addView(Ui.row(this,
            Ui.button(this, "♥ Like") { sendReel(Reel.LIKE) },
            Ui.button(this, "⏯ Pause") { sendReel(Reel.PAUSE) }
        ))
        shortsBox.addView(Ui.gap(this, 6f))
        autoSecs = Prefs.int(this, "auto_secs", 15)
        val autoLabel = Ui.text(this, "", 13f)
        autoBox = CheckBox(this).apply {
            setTextColor(Color.parseColor("#C9D4E0")); textSize = 13f
            text = "Auto next"
        }
        val autoSeek = SeekBar(this).apply { max = 57; progress = autoSecs - 3 }
        fun labelAuto() { autoLabel.text = "every ${autoSecs}s" }
        labelAuto()
        autoSeek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar, p: Int, fromUser: Boolean) {
                autoSecs = p + 3; Prefs.putInt(this@ControllerActivity, "auto_secs", autoSecs); labelAuto()
                if (autoBox.isChecked) restartAuto()
            }
            override fun onStartTrackingTouch(s: SeekBar) {}
            override fun onStopTrackingTouch(s: SeekBar) {}
        })
        autoBox.setOnCheckedChangeListener { _, c -> if (c) restartAuto() else stopAuto() }
        shortsBox.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(autoBox)
            addView(autoSeek, LinearLayout.LayoutParams(0, -2, 1f))
            addView(autoLabel)
        })
        val endBox = CheckBox(this).apply {
            setTextColor(Color.parseColor("#C9D4E0")); textSize = 13f
            text = "Next video when the current one ends (Wi-Fi)"
            isChecked = Prefs.bool(this@ControllerActivity, "auto_end_ctl")
        }
        endBox.setOnCheckedChangeListener { b, c ->
            Prefs.putBool(this, "auto_end_ctl", c)
            val w = wifi
            if (w == null) {
                status.text = if (mode == "bt")
                    "Next-at-end needs Wi-Fi mode (the other phone has to watch the video). You can also turn it on in the other phone's receiver screen."
                else "Connect first, then tick this again."
                if (w == null) b.isChecked = false
            } else w.autoEnd(c)
        }
        shortsBox.addView(endBox)
        shortsArea = shortsBox
        shortsArea.visibility = View.GONE

        col.addView(padArea, LinearLayout.LayoutParams(-1, 0, 1f))
        col.addView(shortsArea, LinearLayout.LayoutParams(-1, 0, 1f))
        col.addView(Ui.gap(this, 6f))

        shortsBtn = Ui.button(this, "Reels / Shorts mode") { setShorts(!shortsOn) }
        val gameBtn = Ui.button(this, "Game pad (BGMI)", "#7A3A2E") { openGamepad() }
        col.addView(Ui.row(this, shortsBtn, gameBtn), LinearLayout.LayoutParams(-1, Ui.dp(this, 46f)))
        col.addView(Ui.gap(this, 6f))
        col.addView(Ui.row(this,
            Ui.button(this, "Back") { transport?.key(Key.BACK) },
            Ui.button(this, "Home") { transport?.key(Key.HOME) },
            Ui.button(this, "Recents") { transport?.key(Key.RECENTS) },
            Ui.button(this, "Alerts") { transport?.key(Key.NOTIFICATIONS) }
        ))
        col.addView(Ui.gap(this, 6f))

        typeBox = EditText(this).apply {
            hint = "Type here to type on the other phone"
            setHintTextColor(Color.parseColor("#6D7F94"))
            setTextColor(Color.WHITE)
            background = Ui.rounded(Ui.CARD, Ui.dp(this@ControllerActivity, 12f).toFloat())
            val p = Ui.dp(this@ControllerActivity, 12f); setPadding(p, p, p, p)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            imeOptions = EditorInfo.IME_ACTION_SEND or EditorInfo.IME_FLAG_NO_EXTRACT_UI
            setSingleLine(true)
        }
        typeBox.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) {
                if (suppressWatcher) return
                val now = s?.toString() ?: ""
                sendDiff(lastTyped, now)
                lastTyped = now
            }
        })
        typeBox.setOnEditorActionListener { _, _, _ ->
            transport?.key(Key.ENTER)
            suppressWatcher = true; typeBox.setText(""); suppressWatcher = false
            lastTyped = ""
            true
        }
        val bksp = Ui.button(this, "⌫") { transport?.key(Key.BACKSPACE) }
        val enter = Ui.button(this, "Enter") { transport?.key(Key.ENTER) }
        val typeRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(typeBox, LinearLayout.LayoutParams(0, -2, 1f))
            addView(bksp, LinearLayout.LayoutParams(Ui.dp(this@ControllerActivity, 56f), -2).apply { leftMargin = Ui.dp(this@ControllerActivity, 6f) })
            addView(enter, LinearLayout.LayoutParams(Ui.dp(this@ControllerActivity, 72f), -2).apply { leftMargin = Ui.dp(this@ControllerActivity, 6f) })
        }
        col.addView(typeRow)

        setContentView(col)
        setMode(mode)
    }

    private fun speedOf(p: Int): Float = 0.4f + p * 0.1f

    private fun openGamepad() {
        if (wifi == null) {
            status.text = "The game pad needs Wi-Fi mode: pick Wi-Fi, tap Connect, then open the game pad."
            return
        }
        startActivity(Intent(this, GamepadActivity::class.java))
    }

    // ---------------- Reels / Shorts ----------------

    private fun sendReel(r: Reel) {
        val t = transport
        if (t == null) { status.text = "Not connected yet. Tap Connect first."; return }
        t.reel(r)
        if (r == Reel.NEXT || r == Reel.PREV) { if (autoBox.isChecked) restartAuto() }
    }

    private fun setShorts(on: Boolean) {
        shortsOn = on
        padArea.visibility = if (on) View.GONE else View.VISIBLE
        shortsArea.visibility = if (on) View.VISIBLE else View.GONE
        shortsBtn.text = if (on) "Back to touchpad" else "Reels / Shorts mode"
        shortsBtn.background = Ui.rounded(if (on) "#5A2E7A" else Ui.CARD, Ui.dp(this, 12f).toFloat())
        if (!on) { autoBox.isChecked = false; stopAuto() }
        if (on && mode == "bt") status.text = "Bluetooth: first move the pointer onto the video with the touchpad, then use these controls."
    }

    private val autoTick = object : Runnable {
        override fun run() {
            transport?.reel(Reel.NEXT)
            ui.postDelayed(this, autoSecs * 1000L)
        }
    }

    private fun restartAuto() {
        ui.removeCallbacks(autoTick)
        ui.postDelayed(autoTick, autoSecs * 1000L)
        shorts.autoLine = "Auto next is on: every ${autoSecs}s"
    }

    private fun stopAuto() {
        ui.removeCallbacks(autoTick)
        shorts.autoLine = ""
    }

    private fun holdButton(label: String, btn: Int): Button {
        val b = Ui.button(this, label)
        b.setOnTouchListener { v, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { v.isPressed = true; v.alpha = 0.6f; transport?.press(btn) }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { v.isPressed = false; v.alpha = 1f; transport?.release(btn) }
            }
            true
        }
        return b
    }

    /** Turns edits in the box into typed characters and backspaces on the other phone. */
    private fun sendDiff(old: String, now: String) {
        val t = transport ?: return
        var i = 0
        while (i < old.length && i < now.length && old[i] == now[i]) i++
        repeat(old.length - i) { t.key(Key.BACKSPACE) }
        if (i < now.length) t.typeText(now.substring(i))
    }

    private fun setStatus(s: String) { runOnUiThread { status.text = s } }

    private fun setMode(m: String) {
        if (m == "bt" && Build.VERSION.SDK_INT < 28) {
            Toast.makeText(this, "Bluetooth mouse mode needs Android 9 or newer on this phone.", Toast.LENGTH_LONG).show()
            setMode("wifi"); return
        }
        if (m != mode) disconnectAll()
        mode = m
        Prefs.putStr(this, "mode", m)
        btMode.background = Ui.rounded(if (m == "bt") "#2F5E9E" else Ui.CARD, Ui.dp(this, 12f).toFloat())
        wifiMode.background = Ui.rounded(if (m == "wifi") "#2F5E9E" else Ui.CARD, Ui.dp(this, 12f).toFloat())
        if (transport == null) status.text = if (m == "bt")
            "Bluetooth mode: no app needed on the other phone. Tap Connect."
        else "Wi-Fi mode: open TouchMouse on the other phone and turn on its receiver, then tap Connect."
    }

    private fun disconnectAll() {
        wifi?.close(); wifi = null; Link.wifi = null
        if (Build.VERSION.SDK_INT >= 28 && transport is BtHid.BtTransport) BtHid.disconnect()
        transport = null; pad.transport = null
    }

    private fun connect() {
        if (mode == "bt") connectBt() else connectWifi()
    }

    // ---------------- Bluetooth ----------------

    private fun connectBt() {
        if (Build.VERSION.SDK_INT < 28) return
        if (Build.VERSION.SDK_INT >= 31) {
            val need = arrayOf(Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_ADVERTISE)
                .filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
            if (need.isNotEmpty()) { requestPermissions(need.toTypedArray(), 7); return }
        }
        BtHid.listener = { s -> setStatus(s) }
        if (!BtHid.start(this)) { status.text = BtHid.lastStatus; return }
        val bt = BtHid.BtTransport(resources.displayMetrics.density)
        transport = bt; pad.transport = bt
        showBtDevices()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 7) {
            if (grantResults.isNotEmpty() && grantResults.all { it == PackageManager.PERMISSION_GRANTED }) connectBt()
            else status.text = "TouchMouse needs the Nearby devices permission for Bluetooth mode."
        }
    }

    private fun showBtDevices() {
        if (Build.VERSION.SDK_INT < 28) return
        val adapter = BtHid.adapter ?: return
        val devices: List<BluetoothDevice> = try { adapter.bondedDevices?.toList() ?: emptyList() } catch (_: Exception) { emptyList() }
        val lastAddr = Prefs.str(this, "bt_addr")
        val sorted = devices.sortedByDescending { it.address == lastAddr }
        val names = ArrayList<String>()
        for (d in sorted) names.add(BtHid.nameOf(d) + if (d.address == lastAddr) "  (last used)" else "")
        names.add("Pair a new phone…")
        if (BtHid.isConnected) names.add("Disconnect")
        AlertDialog.Builder(this)
            .setTitle("Pick the phone to control")
            .setItems(names.toTypedArray()) { _, which ->
                when {
                    which < sorted.size -> BtHid.connect(this, sorted[which])
                    names[which] == "Disconnect" -> BtHid.disconnect()
                    else -> pairNew()
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun pairNew() {
        try {
            startActivity(Intent(BluetoothAdapter.ACTION_REQUEST_DISCOVERABLE)
                .putExtra(BluetoothAdapter.EXTRA_DISCOVERABLE_DURATION, 180))
        } catch (_: Exception) { }
        val myName = try { BtHid.adapter?.name ?: "this phone" } catch (_: Exception) { "this phone" }
        AlertDialog.Builder(this)
            .setTitle("Pair the phones")
            .setMessage(
                "1. Allow this phone to be visible (the box that just opened).\n\n" +
                "2. On the other phone open Settings > Bluetooth > Pair new device, and tap \"$myName\".\n\n" +
                "3. Accept the pairing code on both phones.\n\n" +
                "4. Usually it connects by itself and a mouse pointer appears on the other phone. " +
                "If not, tap Connect here and pick that phone.")
            .setPositiveButton("OK", null)
            .show()
    }

    // ---------------- Wi-Fi ----------------

    private fun connectWifi() {
        val waiting = AlertDialog.Builder(this)
            .setTitle("Looking for the other phone…")
            .setMessage("Both phones must be on the same Wi-Fi, or one phone on the other's hotspot, with the receiver turned on.")
            .setCancelable(true)
            .show()
        Thread {
            val found = WifiTransport.discover()
            runOnUiThread {
                if (isFinishing) return@runOnUiThread
                waiting.dismiss()
                showWifiChoices(found)
            }
        }.start()
    }

    private fun showWifiChoices(found: List<Pair<String, InetAddress>>) {
        val labels = ArrayList<String>()
        for ((name, addr) in found) labels.add("$name  (${addr.hostAddress})")
        val lastIp = Prefs.str(this, "wifi_ip")
        if (lastIp.isNotEmpty() && found.none { it.second.hostAddress == lastIp }) labels.add("Last used: $lastIp")
        labels.add("Type the address…")
        AlertDialog.Builder(this)
            .setTitle(if (found.isEmpty()) "No receiver found automatically" else "Pick the phone to control")
            .setItems(labels.toTypedArray()) { _, which ->
                when {
                    which < found.size -> askPin(found[which].second.hostAddress ?: "")
                    labels[which].startsWith("Last used") -> askPin(lastIp)
                    else -> askAddress()
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun askAddress() {
        val box = EditText(this).apply {
            hint = "e.g. 192.168.1.23"
            inputType = InputType.TYPE_CLASS_PHONE
            setText(Prefs.str(this@ControllerActivity, "wifi_ip"))
        }
        AlertDialog.Builder(this)
            .setTitle("Address of the other phone")
            .setMessage("It is shown on the other phone's receiver screen.")
            .setView(box)
            .setPositiveButton("Next") { _, _ -> askPin(box.text.toString().trim()) }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun askPin(ip: String) {
        if (ip.isEmpty()) return
        val box = EditText(this).apply {
            hint = "4-digit PIN"
            inputType = InputType.TYPE_CLASS_NUMBER
            setText(Prefs.str(this@ControllerActivity, "wifi_pin"))
        }
        AlertDialog.Builder(this)
            .setTitle("PIN shown on the other phone")
            .setView(box)
            .setPositiveButton("Connect") { _, _ -> openWifi(ip, box.text.toString().trim()) }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun openWifi(ip: String, pin: String) {
        status.text = "Connecting to $ip…"
        Thread {
            val addr = try { InetAddress.getByName(ip) } catch (_: Exception) { null }
            if (addr == null) { setStatus("That address doesn't look right: $ip"); return@Thread }
            val w = WifiTransport(addr, pin)
            val ans = w.ping(1500) ?: w.ping(1500)
            runOnUiThread {
                when {
                    ans == null -> {
                        w.close()
                        status.text = "No answer from $ip. Check the receiver is on and both phones share the same Wi-Fi or hotspot."
                    }
                    ans == "BADPIN" -> { w.close(); status.text = "Wrong PIN. Check the PIN on the other phone." }
                    else -> {
                        wifi?.close()
                        wifi = w; transport = w; pad.transport = w; Link.wifi = w
                        Prefs.putStr(this, "wifi_ip", ip); Prefs.putStr(this, "wifi_pin", pin)
                        val name = ans.split("|").getOrNull(1) ?: ip
                        status.text = "Connected to $name by Wi-Fi"
                        startKeepAlive(name)
                        if (Prefs.bool(this, "auto_end_ctl")) w.autoEnd(true)
                    }
                }
            }
        }.start()
    }

    private fun startKeepAlive(name: String) {
        keepAlive?.interrupt()
        keepAlive = Thread {
            var misses = 0
            while (alive && !Thread.currentThread().isInterrupted) {
                try { Thread.sleep(3000) } catch (_: InterruptedException) { break }
                val w = wifi ?: break
                val ans = w.ping(1200)
                if (ans != null && ans.startsWith("OK|")) {
                    if (misses > 0) setStatus("Connected to $name by Wi-Fi")
                    misses = 0
                } else {
                    misses++
                    if (misses >= 2) setStatus("Lost contact with $name. It may be asleep or off the Wi-Fi.")
                }
            }
        }.apply { isDaemon = true; start() }
    }

    override fun onResume() {
        super.onResume()
        if (mode == "bt" && Build.VERSION.SDK_INT >= 28 && transport is BtHid.BtTransport) {
            BtHid.listener = { s -> setStatus(s) }
            status.text = BtHid.lastStatus
        }
    }

    override fun onDestroy() {
        ui.removeCallbacks(autoTick)
        alive = false
        keepAlive?.interrupt()
        wifi?.close()
        if (Link.wifi === wifi) Link.wifi = null
        if (Build.VERSION.SDK_INT >= 28 && isFinishing) { BtHid.listener = null; BtHid.stop() }
        super.onDestroy()
    }
}
