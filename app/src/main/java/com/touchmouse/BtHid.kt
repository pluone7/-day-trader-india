package com.touchmouse

import android.annotation.SuppressLint
import android.annotation.TargetApi
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothHidDevice
import android.bluetooth.BluetoothHidDeviceAppSdpSettings
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.Context
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Makes this phone show up to another phone as a Bluetooth mouse + keyboard
 * (Bluetooth HID device profile, Android 9+). The other phone needs no app.
 */
@SuppressLint("MissingPermission")
@TargetApi(28)
object BtHid {
    // Report 1: mouse (3 buttons, X, Y, wheel, horizontal pan)
    // Report 2: keyboard (modifiers, reserved, 6 keys)
    // Report 3: consumer control (one 16-bit usage, for Home and Back)
    private val DESCRIPTOR = byteArrayOf(
        0x05, 0x01, 0x09, 0x02, 0xA1.toByte(), 0x01, 0x85.toByte(), 0x01,
        0x09, 0x01, 0xA1.toByte(), 0x00,
        0x05, 0x09, 0x19, 0x01, 0x29, 0x03, 0x15, 0x00, 0x25, 0x01,
        0x95.toByte(), 0x03, 0x75, 0x01, 0x81.toByte(), 0x02,
        0x95.toByte(), 0x01, 0x75, 0x05, 0x81.toByte(), 0x03,
        0x05, 0x01, 0x09, 0x30, 0x09, 0x31, 0x09, 0x38,
        0x15, 0x81.toByte(), 0x25, 0x7F, 0x75, 0x08, 0x95.toByte(), 0x03, 0x81.toByte(), 0x06,
        0x05, 0x0C, 0x0A, 0x38, 0x02, 0x15, 0x81.toByte(), 0x25, 0x7F, 0x75, 0x08, 0x95.toByte(), 0x01, 0x81.toByte(), 0x06,
        0xC0.toByte(), 0xC0.toByte(),

        0x05, 0x01, 0x09, 0x06, 0xA1.toByte(), 0x01, 0x85.toByte(), 0x02,
        0x05, 0x07, 0x19, 0xE0.toByte(), 0x29, 0xE7.toByte(), 0x15, 0x00, 0x25, 0x01,
        0x75, 0x01, 0x95.toByte(), 0x08, 0x81.toByte(), 0x02,
        0x95.toByte(), 0x01, 0x75, 0x08, 0x81.toByte(), 0x03,
        0x95.toByte(), 0x06, 0x75, 0x08, 0x15, 0x00, 0x25, 0x65,
        0x05, 0x07, 0x19, 0x00, 0x29, 0x65, 0x81.toByte(), 0x00,
        0xC0.toByte(),

        0x05, 0x0C, 0x09, 0x01, 0xA1.toByte(), 0x01, 0x85.toByte(), 0x03,
        0x15, 0x00, 0x26, 0xFF.toByte(), 0x03, 0x19, 0x00, 0x2A, 0xFF.toByte(), 0x03,
        0x75, 0x10, 0x95.toByte(), 0x01, 0x81.toByte(), 0x00,
        0xC0.toByte()
    )

    var hid: BluetoothHidDevice? = null
        private set
    var registered = false
        private set
    var host: BluetoothDevice? = null
        private set
    var adapter: BluetoothAdapter? = null
        private set
    /** Called on a background thread with a status line for the screen. */
    @Volatile var listener: ((String) -> Unit)? = null
    @Volatile var lastStatus = "Not connected"
        private set

    private var pendingConnect: BluetoothDevice? = null
    private val exec = Executors.newSingleThreadExecutor()
    private val textExec = Executors.newSingleThreadExecutor()
    private var appCtx: Context? = null

    private fun status(s: String) { lastStatus = s; listener?.invoke(s) }

    fun nameOf(d: BluetoothDevice?): String = try { d?.name ?: d?.address ?: "?" } catch (_: Exception) { "?" }

    val isConnected: Boolean get() = host != null

    /** Returns false if Bluetooth is missing or off. */
    fun start(ctx: Context): Boolean {
        appCtx = ctx.applicationContext
        val bm = ctx.getSystemService(BluetoothManager::class.java)
        val a = bm?.adapter
        if (a == null) { status("This phone has no Bluetooth. Use Wi-Fi mode."); return false }
        adapter = a
        if (!a.isEnabled) { status("Turn Bluetooth on, then tap Connect again."); return false }
        if (hid != null) { if (!registered) register(); return true }
        status("Starting Bluetooth mouse…")
        val ok = a.getProfileProxy(ctx.applicationContext, object : BluetoothProfile.ServiceListener {
            override fun onServiceConnected(profile: Int, proxy: BluetoothProfile) {
                hid = proxy as BluetoothHidDevice
                register()
            }
            override fun onServiceDisconnected(profile: Int) {
                hid = null; registered = false; host = null
                status("Bluetooth mouse stopped. Tap Connect to start again.")
            }
        }, BluetoothProfile.HID_DEVICE)
        if (!ok) status("This phone does not offer Bluetooth mouse mode. Use Wi-Fi mode.")
        return ok
    }

    private fun register() {
        val h = hid ?: return
        val sdp = BluetoothHidDeviceAppSdpSettings(
            "TouchMouse", "Touchpad, mouse and keyboard", "TouchMouse",
            BluetoothHidDevice.SUBCLASS1_COMBO, DESCRIPTOR
        )
        val ok = try { h.registerApp(sdp, null, null, exec, callback) } catch (e: Exception) { false }
        if (!ok) status("Could not start Bluetooth mouse mode on this phone. Turn Bluetooth off and on, or use Wi-Fi mode.")
    }

    private val callback = object : BluetoothHidDevice.Callback() {
        override fun onAppStatusChanged(pluggedDevice: BluetoothDevice?, registered: Boolean) {
            this@BtHid.registered = registered
            if (registered) {
                val p = pendingConnect
                pendingConnect = null
                if (p != null) { status("Connecting to ${nameOf(p)}…"); hid?.connect(p) }
                else if (host == null) status("Bluetooth mouse ready. Tap Connect and pick the other phone.")
            } else {
                host = null
                status("Bluetooth mouse is off. Tap Connect to start it.")
            }
        }

        override fun onConnectionStateChanged(device: BluetoothDevice, state: Int) {
            when (state) {
                BluetoothProfile.STATE_CONNECTED -> {
                    host = device
                    appCtx?.let { Prefs.putStr(it, "bt_addr", device.address) }
                    status("Connected to ${nameOf(device)} by Bluetooth")
                }
                BluetoothProfile.STATE_CONNECTING -> status("Connecting to ${nameOf(device)}…")
                BluetoothProfile.STATE_DISCONNECTING -> status("Disconnecting…")
                BluetoothProfile.STATE_DISCONNECTED -> {
                    if (host == null || host?.address == device.address) host = null
                    status("Not connected to ${nameOf(device)}. Tap Connect.")
                }
            }
        }

        override fun onGetReport(device: BluetoothDevice, type: Byte, id: Byte, bufferSize: Int) {
            val size = when (id.toInt()) { 1 -> 5; 2 -> 8; 3 -> 2; else -> 5 }
            hid?.replyReport(device, type, id, ByteArray(size))
        }

        override fun onSetReport(device: BluetoothDevice, type: Byte, id: Byte, data: ByteArray) {
            hid?.reportError(device, BluetoothHidDevice.ERROR_RSP_SUCCESS)
        }

        override fun onVirtualCableUnplug(device: BluetoothDevice) {
            host = null
            status("The other phone disconnected.")
        }
    }

    fun connect(ctx: Context, d: BluetoothDevice) {
        if (registered && hid != null) {
            status("Connecting to ${nameOf(d)}…")
            val cur = host
            if (cur != null && cur.address != d.address) hid?.disconnect(cur)
            if (hid?.connect(d) != true) status("Could not ask ${nameOf(d)} to connect. Try again, or pair the phones again.")
        } else {
            pendingConnect = d
            start(ctx)
        }
    }

    fun disconnect() { host?.let { hid?.disconnect(it) } }

    fun stop() {
        try {
            host?.let { hid?.disconnect(it) }
            hid?.unregisterApp()
            hid?.let { adapter?.closeProfileProxy(BluetoothProfile.HID_DEVICE, it) }
        } catch (_: Exception) { }
        hid = null; registered = false; host = null
        lastStatus = "Not connected"
    }

    // ---- sending ----
    private var buttons = 0

    fun sendMouse(btn: Int, dx: Int, dy: Int, wheel: Int, pan: Int): Boolean {
        val h = hid ?: return false
        val d = host ?: return false
        val data = byteArrayOf(btn.toByte(), dx.toByte(), dy.toByte(), wheel.toByte(), pan.toByte())
        return try { h.sendReport(d, 1, data) } catch (_: Exception) { false }
    }

    private fun sendKeyboard(mod: Int, key: Int) {
        val h = hid ?: return
        val d = host ?: return
        try {
            h.sendReport(d, 2, byteArrayOf(mod.toByte(), 0, key.toByte(), 0, 0, 0, 0, 0))
        } catch (_: Exception) { }
    }

    private fun sendConsumer(usage: Int) {
        val h = hid ?: return
        val d = host ?: return
        try {
            h.sendReport(d, 3, byteArrayOf((usage and 0xFF).toByte(), ((usage shr 8) and 0xFF).toByte()))
        } catch (_: Exception) { }
    }

    private fun tapKey(mod: Int, key: Int) {
        sendKeyboard(mod, key)
        Thread.sleep(12)
        sendKeyboard(0, 0)
        Thread.sleep(12)
    }

    /** US keyboard layout: char -> (modifier, usage). */
    private fun keyFor(c: Char): Pair<Int, Int>? {
        val shift = 0x02
        return when (c) {
            in 'a'..'z' -> 0 to (0x04 + (c - 'a'))
            in 'A'..'Z' -> shift to (0x04 + (c - 'A'))
            in '1'..'9' -> 0 to (0x1E + (c - '1'))
            '0' -> 0 to 0x27
            '\n' -> 0 to 0x28
            '\t' -> 0 to 0x2B
            ' ' -> 0 to 0x2C
            '-' -> 0 to 0x2D; '_' -> shift to 0x2D
            '=' -> 0 to 0x2E; '+' -> shift to 0x2E
            '[' -> 0 to 0x2F; '{' -> shift to 0x2F
            ']' -> 0 to 0x30; '}' -> shift to 0x30
            '\\' -> 0 to 0x31; '|' -> shift to 0x31
            ';' -> 0 to 0x33; ':' -> shift to 0x33
            '\'' -> 0 to 0x34; '"' -> shift to 0x34
            '`' -> 0 to 0x35; '~' -> shift to 0x35
            ',' -> 0 to 0x36; '<' -> shift to 0x36
            '.' -> 0 to 0x37; '>' -> shift to 0x37
            '/' -> 0 to 0x38; '?' -> shift to 0x38
            '!' -> shift to 0x1E; '@' -> shift to 0x1F; '#' -> shift to 0x20
            '$' -> shift to 0x21; '%' -> shift to 0x22; '^' -> shift to 0x23
            '&' -> shift to 0x24; '*' -> shift to 0x25; '(' -> shift to 0x26
            ')' -> shift to 0x27
            else -> null
        }
    }

    class BtTransport(private val density: Float) : Transport {
        override val label = "Bluetooth"
        private var remX = 0f
        private var remY = 0f
        private var accScrollY = 0f
        private var accScrollX = 0f
        private val step = 14f // dp of finger travel per wheel notch

        override fun move(dx: Float, dy: Float) {
            remX += dx; remY += dy
            var ix = remX.roundToInt(); var iy = remY.roundToInt()
            if (ix == 0 && iy == 0) return
            remX -= ix; remY -= iy
            while (ix != 0 || iy != 0) {
                val sx = ix.coerceIn(-127, 127); val sy = iy.coerceIn(-127, 127)
                sendMouse(buttons, sx, sy, 0, 0)
                ix -= sx; iy -= sy
            }
        }

        override fun scroll(dxDp: Float, dyDp: Float) {
            accScrollY += dyDp; accScrollX += dxDp
            val wheel = (accScrollY / step).toInt()
            val pan = (accScrollX / step).toInt()
            if (wheel == 0 && pan == 0) return
            accScrollY -= wheel * step; accScrollX -= pan * step
            // finger up (negative dy) => content up => wheel down (negative)
            sendMouse(buttons, 0, 0, wheel.coerceIn(-127, 127), (-pan).coerceIn(-127, 127))
            if (abs(dyDp) > abs(dxDp) * 2) accScrollX = 0f
        }

        override fun press(button: Int) {
            buttons = buttons or (if (button == Transport.RIGHT) 2 else 1)
            sendMouse(buttons, 0, 0, 0, 0)
        }

        override fun release(button: Int) {
            buttons = buttons and (if (button == Transport.RIGHT) 2 else 1).inv()
            sendMouse(buttons, 0, 0, 0, 0)
        }

        override fun click(button: Int) { press(button); release(button) }

        override fun typeText(text: String) {
            textExec.execute {
                for (c in text) {
                    val k = keyFor(c) ?: continue
                    tapKey(k.first, k.second)
                }
            }
        }

        override fun key(k: Key) {
            textExec.execute {
                when (k) {
                    Key.BACK -> { sendConsumer(0x0224); Thread.sleep(15); sendConsumer(0) }
                    Key.HOME -> { sendConsumer(0x0223); Thread.sleep(15); sendConsumer(0) }
                    Key.RECENTS -> tapKey(0x04, 0x2B)        // Alt + Tab
                    Key.NOTIFICATIONS -> tapKey(0x08, 0x11)  // Meta + N
                    Key.BACKSPACE -> tapKey(0, 0x2A)
                    Key.ENTER -> tapKey(0, 0x28)
                }
            }
        }

        /**
         * Reels/Shorts over Bluetooth: a quick mouse drag at the pointer (put the pointer on the video first),
         * then the pointer is moved back to where it was.
         */
        override fun reel(a: Reel) {
            textExec.execute {
                when (a) {
                    Reel.NEXT -> swipe(-1)
                    Reel.PREV -> swipe(1)
                    Reel.PAUSE -> { sendMouse(1, 0, 0, 0, 0); Thread.sleep(30); sendMouse(0, 0, 0, 0, 0) }
                    Reel.LIKE -> {
                        sendMouse(1, 0, 0, 0, 0); Thread.sleep(30); sendMouse(0, 0, 0, 0, 0)
                        Thread.sleep(80)
                        sendMouse(1, 0, 0, 0, 0); Thread.sleep(30); sendMouse(0, 0, 0, 0, 0)
                    }
                }
            }
        }

        private fun swipe(dir: Int) {
            sendMouse(1, 0, 0, 0, 0); Thread.sleep(25)
            repeat(14) { sendMouse(1, 0, dir * 45, 0, 0); Thread.sleep(8) }
            sendMouse(0, 0, 0, 0, 0)
            Thread.sleep(200)
            repeat(14) { sendMouse(0, 0, -dir * 45, 0, 0); Thread.sleep(8) }
        }

        override fun close() { buttons = 0 }
    }
}
