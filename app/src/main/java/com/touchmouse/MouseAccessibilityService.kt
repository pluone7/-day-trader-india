package com.touchmouse

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.Base64
import android.util.DisplayMetrics
import android.view.Display
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress

/**
 * Wi-Fi receiver: listens for the touchpad phone, draws a cursor arrow and
 * performs taps, long presses, drags, scrolls, typing and system keys.
 */
class MouseAccessibilityService : AccessibilityService() {
    companion object { @Volatile var running = false }

    private val main = Handler(Looper.getMainLooper())
    private lateinit var wm: WindowManager
    private var cursor: CursorView? = null
    private var lp: WindowManager.LayoutParams? = null
    @Volatile private var sock: DatagramSocket? = null
    private var mlock: WifiManager.MulticastLock? = null
    private var cx = 300f
    private var cy = 600f
    private var sw = 1080
    private var sh = 2340
    private var density = 2.75f
    @Volatile private var pin = "----"

    override fun onServiceConnected() {
        super.onServiceConnected()
        running = true
        wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        density = resources.displayMetrics.density
        readScreen()
        cx = sw / 2f; cy = sh / 2f
        pin = Prefs.pin(this)
        addCursor()
        try {
            mlock = (applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager)
                .createMulticastLock("touchmouse").apply { setReferenceCounted(false); acquire() }
        } catch (_: Exception) { }
        startServer()
        main.postDelayed(endWatch, 1000)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val e = event ?: return
        val pkg = e.packageName?.toString() ?: return
        if (e.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            if (pkg != lastPkg) { lastPkg = pkg; newVideo() }
            return
        }
        if (e.eventType == AccessibilityEvent.TYPE_VIEW_SCROLLED && pkg in VIDEO_APPS) {
            // A new Reel/Short came up (by us or by hand): watch it from the beginning.
            val cls = e.className?.toString() ?: ""
            val pager = cls.contains("RecyclerView") || cls.contains("ViewPager")
            if (pager && e.fromIndex >= 0 && e.fromIndex != lastIndex) { lastIndex = e.fromIndex; newVideo() }
        }
    }
    override fun onInterrupt() {}

    override fun onDestroy() {
        running = false
        main.removeCallbacks(endWatch)
        try { sock?.close() } catch (_: Exception) { }
        try { mlock?.release() } catch (_: Exception) { }
        cursor?.let { try { wm.removeView(it) } catch (_: Exception) { } }
        cursor = null
        super.onDestroy()
    }

    @Suppress("DEPRECATION")
    private fun readScreen() {
        if (Build.VERSION.SDK_INT >= 30) {
            val b = wm.currentWindowMetrics.bounds
            sw = b.width(); sh = b.height()
        } else {
            val m = DisplayMetrics()
            wm.defaultDisplay.getRealMetrics(m)
            sw = m.widthPixels; sh = m.heightPixels
        }
    }

    // ---------------- cursor ----------------

    inner class CursorView(ctx: Context) : View(ctx) {
        private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; style = Paint.Style.FILL }
        private val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK; style = Paint.Style.STROKE; strokeWidth = 1.6f * density; strokeJoin = Paint.Join.ROUND
        }
        var down = false
            set(v) { field = v; invalidate() }
        override fun onDraw(c: Canvas) {
            val s = density
            val p = Path().apply {
                moveTo(2f * s, 2f * s); lineTo(2f * s, 21f * s); lineTo(7f * s, 16.5f * s)
                lineTo(10.5f * s, 24f * s); lineTo(13.5f * s, 22.6f * s); lineTo(10f * s, 15.3f * s)
                lineTo(16.5f * s, 15.3f * s); close()
            }
            fill.color = if (down) Color.parseColor("#7FB3FF") else Color.WHITE
            c.drawPath(p, fill); c.drawPath(p, edge)
        }
    }

    private fun addCursor() {
        val size = (28 * density).toInt()
        val params = WindowManager.LayoutParams(
            size, size,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        )
        params.gravity = Gravity.TOP or Gravity.START
        if (Build.VERSION.SDK_INT >= 30) params.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        else if (Build.VERSION.SDK_INT >= 28) params.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        params.x = cx.toInt(); params.y = cy.toInt()
        val v = CursorView(this)
        try { wm.addView(v, params); cursor = v; lp = params } catch (_: Exception) { }
    }

    private val dim = Runnable { cursor?.alpha = 0.35f }

    private fun placeCursor() {
        val v = cursor ?: return
        val p = lp ?: return
        p.x = cx.toInt(); p.y = cy.toInt()
        v.alpha = 1f
        try { wm.updateViewLayout(v, p) } catch (_: Exception) { }
        main.removeCallbacks(dim); main.postDelayed(dim, 6000)
    }

    private fun moveBy(dx: Float, dy: Float) {
        readScreen()
        cx = (cx + dx).coerceIn(0f, (sw - 1).toFloat())
        cy = (cy + dy).coerceIn(0f, (sh - 1).toFloat())
        placeCursor()
        if (finger.active && fingerMode == MODE_DRAG) { finger.targetX = cx; finger.targetY = cy }
    }

    // ---------------- network ----------------

    private fun startServer() {
        Thread {
            try {
                val s = DatagramSocket(null)
                s.reuseAddress = true
                s.broadcast = true
                s.bind(InetSocketAddress(Proto.PORT))
                sock = s
                val buf = ByteArray(8192)
                while (!s.isClosed) {
                    val p = DatagramPacket(buf, buf.size)
                    s.receive(p)
                    val msg = String(p.data, 0, p.length, Charsets.UTF_8)
                    try { handle(s, msg, p.address, p.port) } catch (_: Exception) { }
                }
            } catch (_: Exception) { }
        }.apply { isDaemon = true; name = "touchmouse-rx"; start() }
    }

    private fun reply(s: DatagramSocket, text: String, a: InetAddress, port: Int) {
        val b = text.toByteArray(Charsets.UTF_8)
        try { s.send(DatagramPacket(b, b.size, a, port)) } catch (_: Exception) { }
    }

    private fun deviceName(): String =
        try { Settings.Global.getString(contentResolver, "device_name") } catch (_: Exception) { null }
            ?: Build.MODEL ?: "Android phone"

    private fun handle(s: DatagramSocket, msg: String, from: InetAddress, port: Int) {
        if (msg == Proto.DISCOVER) { reply(s, Proto.HERE + "|" + deviceName(), from, port); return }
        val bar = msg.indexOf('|')
        if (bar < 0) return
        val gotPin = msg.substring(0, bar)
        val body = msg.substring(bar + 1)
        pin = Prefs.pin(this)
        if (gotPin != pin) { if (body == "H") reply(s, "BADPIN", from, port); return }
        val parts = body.split(' ')
        when (parts[0]) {
            "H" -> reply(s, "OK|" + deviceName().replace("|", " ") + "|" + sw + "|" + sh, from, port)
            "M" -> { val dx = parts[1].toFloat(); val dy = parts[2].toFloat(); main.post { moveBy(dx, dy) } }
            "C" -> { val right = parts.getOrNull(1) == "R"; main.post { if (right) longPress() else tap() } }
            "D" -> main.post { dragStart() }
            "U" -> main.post { dragEnd() }
            "S" -> { val dx = parts[1].toFloat(); val dy = parts[2].toFloat(); main.post { scroll(dx, dy) } }
            "T" -> {
                val t = String(Base64.decode(parts[1], Base64.NO_WRAP), Charsets.UTF_8)
                main.post { typeText(t) }
            }
            "K" -> { val k = parts.getOrNull(1) ?: ""; main.post { key(k) } }
            "R" -> { val a = parts.getOrNull(1) ?: ""; main.post { reel(a) } }
            "A" -> { val on = parts.getOrNull(1) == "1"; Prefs.putBool(this, "auto_end", on); main.post { newVideo() } }
        }
    }

    // ---------------- gestures ----------------

    private fun line(x1: Float, y1: Float, x2: Float, y2: Float): Path =
        Path().apply { moveTo(x1, y1); lineTo(x2, y2) }

    private fun flash() {
        cursor?.down = true
        main.postDelayed({ cursor?.down = false }, 150)
    }

    private fun tap() {
        if (finger.active) return
        flash()
        val st = GestureDescription.StrokeDescription(line(cx, cy, cx, cy), 0, 40)
        dispatchGesture(GestureDescription.Builder().addStroke(st).build(), null, null)
    }

    private fun longPress() {
        if (finger.active) return
        flash()
        val st = GestureDescription.StrokeDescription(line(cx, cy, cx, cy), 0, 700)
        dispatchGesture(GestureDescription.Builder().addStroke(st).build(), null, null)
    }

    private val MODE_DRAG = 1
    private val MODE_SCROLL = 2
    private var fingerMode = 0

    /** A virtual finger that stays down across many short continued strokes. */
    private inner class Finger {
        var active = false
        var ending = false
        var stroke: GestureDescription.StrokeDescription? = null
        var lastX = 0f
        var lastY = 0f
        var targetX = 0f
        var targetY = 0f

        private val cb = object : AccessibilityService.GestureResultCallback() {
            override fun onCompleted(gestureDescription: GestureDescription?) { step() }
            override fun onCancelled(gestureDescription: GestureDescription?) { reset() }
        }

        fun start(x: Float, y: Float) {
            active = true; ending = false
            lastX = x; lastY = y; targetX = x; targetY = y
            send(GestureDescription.StrokeDescription(line(x, y, x, y), 0, 40, true))
        }

        private fun send(st: GestureDescription.StrokeDescription) {
            stroke = st
            val ok = try {
                dispatchGesture(GestureDescription.Builder().addStroke(st).build(), cb, main)
            } catch (_: Exception) { false }
            if (!ok) reset()
        }

        fun step() {
            val prev = stroke ?: return
            if (!active) return
            val end = ending
            val tx = targetX; val ty = targetY
            val next = try {
                prev.continueStroke(line(lastX, lastY, tx, ty), 0, if (end) 20 else 40, !end)
            } catch (_: Exception) { reset(); return }
            lastX = tx; lastY = ty
            if (end) {
                stroke = null; active = false; ending = false
                try { dispatchGesture(GestureDescription.Builder().addStroke(next).build(), null, null) } catch (_: Exception) { }
                cursor?.down = false
            } else send(next)
        }

        fun release() { if (active) ending = true }
        fun reset() { active = false; ending = false; stroke = null; cursor?.down = false }
    }

    private val finger = Finger()

    private fun dragStart() {
        if (finger.active) return
        fingerMode = MODE_DRAG
        cursor?.down = true
        finger.start(cx, cy)
    }

    private fun dragEnd() {
        if (fingerMode == MODE_DRAG) finger.release()
    }

    private val scrollIdle = Runnable { if (fingerMode == MODE_SCROLL) finger.release() }

    private fun scroll(dxDp: Float, dyDp: Float) {
        readScreen()
        val gain = density * 1.5f
        if (!finger.active) {
            fingerMode = MODE_SCROLL
            val sx = cx.coerceIn(sw * 0.12f, sw * 0.88f)
            val sy = cy.coerceIn(sh * 0.18f, sh * 0.82f)
            finger.start(sx, sy)
        } else if (fingerMode != MODE_SCROLL || finger.ending) return
        finger.targetX = (finger.targetX + dxDp * gain).coerceIn(4f, sw - 4f)
        finger.targetY = (finger.targetY + dyDp * gain).coerceIn(4f, sh - 4f)
        val nearEdge = finger.targetY < sh * 0.06f || finger.targetY > sh * 0.94f ||
            finger.targetX < sw * 0.03f || finger.targetX > sw * 0.97f
        if (nearEdge) finger.release()
        main.removeCallbacks(scrollIdle)
        main.postDelayed(scrollIdle, 160)
    }

    // ---------------- Reels / Shorts ----------------

    private fun reel(a: String) {
        if (a == "NEXT" || a == "PREV") newVideo()
        readScreen()
        if (finger.active) finger.reset()
        val x = sw / 2f
        val mid = sh * 0.5f
        val g = GestureDescription.Builder()
        when (a) {
            "NEXT" -> g.addStroke(GestureDescription.StrokeDescription(line(x, sh * 0.72f, x, sh * 0.26f), 0, 220))
            "PREV" -> g.addStroke(GestureDescription.StrokeDescription(line(x, sh * 0.28f, x, sh * 0.74f), 0, 220))
            "PAUSE" -> g.addStroke(GestureDescription.StrokeDescription(line(x, mid, x, mid), 0, 40))
            "LIKE" -> {
                g.addStroke(GestureDescription.StrokeDescription(line(x, mid, x, mid), 0, 40))
                g.addStroke(GestureDescription.StrokeDescription(line(x, mid, x, mid), 130, 40))
            }
            else -> return
        }
        try { dispatchGesture(g.build(), null, null) } catch (_: Exception) { }
    }

    // ---------------- next video when the current one ends ----------------
    // Two signals, whichever answers first:
    // 1. A progress bar the app exposes to accessibility reaching the end or jumping back to the start.
    // 2. (Android 11+) The picture coming back to how it looked in the first seconds: Reels and Shorts
    //    loop to the start when they finish.

    private val VIDEO_APPS = setOf("com.instagram.android", "com.google.android.youtube", "com.instagram.lite")
    private var videoStart = 0L
    private var lastPageChange = 0L
    private var lastPkg = ""
    private var lastIndex = -1
    private val refs = ArrayList<IntArray>()
    private var maxDiff = 0
    private var lastProgress = -1f
    private var shotBusy = false

    private fun newVideo() {
        videoStart = System.currentTimeMillis()
        lastPageChange = videoStart
        refs.clear(); maxDiff = 0; lastProgress = -1f
    }

    private val endWatch = object : Runnable {
        override fun run() {
            try { checkEnd() } catch (_: Exception) { }
            main.postDelayed(this, 1000)
        }
    }

    private fun goNext() {
        reel("NEXT")
    }

    private fun checkEnd() {
        if (!Prefs.bool(this, "auto_end")) return
        if (finger.active) return
        val root = rootInActiveWindow ?: return
        val pkg = root.packageName?.toString() ?: return
        if (pkg !in VIDEO_APPS) { refs.clear(); return }
        val age = System.currentTimeMillis() - videoStart
        if (videoStart == 0L) { newVideo(); return }
        if (age < 1500) return

        // 1. progress bar
        val p = findProgress(root)
        if (p != null) {
            val prev = lastProgress
            lastProgress = p
            if (age > 4000 && (p >= 0.985f || (prev > 0.6f && p < 0.15f))) { goNext(); return }
        }

        // 2. picture back at the start
        if (Build.VERSION.SDK_INT >= 30 && !shotBusy) {
            shotBusy = true
            takeScreenshot(Display.DEFAULT_DISPLAY, { r -> main.post(r) }, object : AccessibilityService.TakeScreenshotCallback {
                override fun onSuccess(result: AccessibilityService.ScreenshotResult) {
                    var sig: IntArray? = null
                    try {
                        val hw = Bitmap.wrapHardwareBuffer(result.hardwareBuffer, result.colorSpace)
                        if (hw != null) { sig = signature(hw); hw.recycle() }
                    } catch (_: Exception) { }
                    try { result.hardwareBuffer.close() } catch (_: Exception) { }
                    shotBusy = false
                    sig?.let { onFrame(it, System.currentTimeMillis() - videoStart) }
                }
                override fun onFailure(errorCode: Int) { shotBusy = false }
            })
        }
    }

    /** Small grey picture of the middle of the screen (skips the top bar and the caption area). */
    private fun signature(hw: Bitmap): IntArray {
        val soft = hw.copy(Bitmap.Config.ARGB_8888, false)
        val top = (soft.height * 0.14f).toInt()
        val h = (soft.height * 0.56f).toInt()
        val crop = Bitmap.createBitmap(soft, 0, top, soft.width, h)
        val small = Bitmap.createScaledBitmap(crop, 18, 30, true)
        val out = IntArray(18 * 30)
        val px = IntArray(18 * 30)
        small.getPixels(px, 0, 18, 0, 0, 18, 30)
        for (i in px.indices) {
            val c = px[i]
            out[i] = (((c shr 16) and 255) * 3 + ((c shr 8) and 255) * 6 + (c and 255)) / 10
        }
        small.recycle(); crop.recycle(); soft.recycle()
        return out
    }

    private fun diff(a: IntArray, b: IntArray): Int {
        var s = 0L
        for (i in a.indices) s += kotlin.math.abs(a[i] - b[i])
        return (s / a.size).toInt()
    }

    private fun onFrame(sig: IntArray, age: Long) {
        if (!Prefs.bool(this, "auto_end")) return
        if (age < 1500) return
        if (age < 4500) { if (refs.size < 3) refs.add(sig); return }
        if (refs.isEmpty()) { refs.add(sig); return }
        val d = refs.minOf { diff(it, sig) }
        if (d > maxDiff) maxDiff = d
        // The video moved on from its opening, and now looks like its opening again: it looped.
        if (age > 6000 && maxDiff >= 16 && d <= maxOf(5, maxDiff / 4)) goNext()
    }

    private fun findProgress(root: AccessibilityNodeInfo): Float? {
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        var seen = 0
        while (queue.isNotEmpty() && seen < 400) {
            val n = queue.removeFirst(); seen++
            val ri = n.rangeInfo
            if (ri != null && ri.max > ri.min && n.isVisibleToUser) {
                val p = (ri.current - ri.min) / (ri.max - ri.min)
                if (p in 0f..1.001f) return p
            }
            for (i in 0 until n.childCount) n.getChild(i)?.let { queue.add(it) }
        }
        return null
    }

    // ---------------- typing and keys ----------------

    private fun focusedInput(): AccessibilityNodeInfo? {
        rootInActiveWindow?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)?.let { return it }
        try {
            for (w in windows) w.root?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)?.let { return it }
        } catch (_: Exception) { }
        return null
    }

    private fun currentText(n: AccessibilityNodeInfo): String {
        if (Build.VERSION.SDK_INT >= 26 && n.isShowingHintText) return ""
        return n.text?.toString() ?: ""
    }

    private fun setText(n: AccessibilityNodeInfo, text: String, cursorPos: Int) {
        val args = Bundle()
        args.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        n.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
        val sel = Bundle()
        sel.putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, cursorPos)
        sel.putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, cursorPos)
        n.performAction(AccessibilityNodeInfo.ACTION_SET_SELECTION, sel)
    }

    private fun selection(n: AccessibilityNodeInfo, len: Int): Pair<Int, Int> {
        val a = n.textSelectionStart; val b = n.textSelectionEnd
        return if (a in 0..len && b in a..len) a to b else len to len
    }

    private fun typeText(t: String) {
        val n = focusedInput() ?: return
        val cur = currentText(n)
        val (a, b) = selection(n, cur.length)
        setText(n, cur.substring(0, a) + t + cur.substring(b), a + t.length)
    }

    private fun backspace() {
        val n = focusedInput() ?: return
        val cur = currentText(n)
        if (cur.isEmpty()) return
        val (a, b) = selection(n, cur.length)
        if (a != b) setText(n, cur.substring(0, a) + cur.substring(b), a)
        else if (a > 0) setText(n, cur.substring(0, a - 1) + cur.substring(a), a - 1)
    }

    private fun enter() {
        val n = focusedInput() ?: return
        if (Build.VERSION.SDK_INT >= 30) {
            n.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id)
        }
    }

    private fun key(k: String) {
        when (k) {
            "BACK" -> performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)
            "HOME" -> performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME)
            "RECENTS" -> performGlobalAction(AccessibilityService.GLOBAL_ACTION_RECENTS)
            "NOTIF" -> performGlobalAction(AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS)
            "BKSP" -> backspace()
            "ENTER" -> enter()
        }
    }
}
