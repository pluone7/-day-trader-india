package com.touchmouse

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.Bundle
import android.os.SystemClock
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.Toast
import kotlin.math.hypot
import kotlin.math.min

/** Landscape game pad that presses the game's on-screen controls on the other phone over Wi-Fi. */
@SuppressLint("ClickableViewAccessibility")
class GamepadActivity : Activity() {
    private var link: WifiTransport? = null
    private var lookGain = 1.6f

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        link = Link.wifi
        if (link == null) {
            Toast.makeText(this, "Connect by Wi-Fi first.", Toast.LENGTH_LONG).show()
            finish(); return
        }
        lookGain = 0.5f + Prefs.int(this, "look_speed", 11) * 0.1f
        val dp = resources.displayMetrics.density
        fun px(v: Float) = (v * dp).toInt()

        val root = FrameLayout(this).apply { setBackgroundColor(Color.parseColor("#0C1118")) }
        root.addView(LookView(this), FrameLayout.LayoutParams(-1, -1))

        root.addView(Ui.text(this, "Left stick: move   ·   Slide anywhere else: look   ·   Hold buttons", 12f, "#6D7F94"),
            FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { bottomMargin = px(6f) })

        val seek = SeekBar(this).apply { max = 35; progress = Prefs.int(this@GamepadActivity, "look_speed", 11) }
        seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar, p: Int, fromUser: Boolean) {
                lookGain = 0.5f + p * 0.1f; Prefs.putInt(this@GamepadActivity, "look_speed", p)
            }
            override fun onStartTrackingTouch(s: SeekBar) {}
            override fun onStopTrackingTouch(s: SeekBar) {}
        })
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            addView(Ui.button(this@GamepadActivity, "Edit layout") {
                link?.game("EDIT")
                Toast.makeText(this@GamepadActivity,
                    "On the game phone: drag each circle onto the game's button, then tap Save there.", Toast.LENGTH_LONG).show()
            })
            addView(Ui.text(this@GamepadActivity, "  Look speed", 12f))
            addView(seek, LinearLayout.LayoutParams(px(140f), -2))
            addView(Ui.button(this@GamepadActivity, "Close") { finish() })
        }
        root.addView(bar, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply { topMargin = px(6f) })

        root.addView(JoystickView(this), FrameLayout.LayoutParams(px(190f), px(190f), Gravity.BOTTOM or Gravity.START).apply {
            leftMargin = px(28f); bottomMargin = px(26f)
        })

        fun btn(id: String, label: String, size: Float, g: Int, side: Float, vert: Float, color: String) {
            val lp = FrameLayout.LayoutParams(px(size), px(size), g)
            if (g and Gravity.START == Gravity.START && g and Gravity.END != Gravity.END) lp.leftMargin = px(side) else lp.rightMargin = px(side)
            if (g and Gravity.TOP == Gravity.TOP) lp.topMargin = px(vert) else lp.bottomMargin = px(vert)
            root.addView(PadButton(this, id, label, color), lp)
        }
        val br = Gravity.BOTTOM or Gravity.END
        btn("fire", "FIRE", 100f, br, 112f, 64f, "#B8403A")
        btn("aim", "Aim", 64f, br, 24f, 196f, "#3D5A80")
        btn("jump", "Jump", 64f, br, 24f, 116f, "#3D5A80")
        btn("prone", "Prone", 60f, br, 24f, 34f, "#3D5A80")
        btn("crouch", "Crouch", 60f, br, 228f, 30f, "#3D5A80")
        btn("reload", "Reload", 60f, br, 228f, 116f, "#3D5A80")
        btn("fire2", "Fire", 66f, Gravity.TOP or Gravity.START, 28f, 70f, "#B8403A")

        setContentView(root)
    }

    override fun onPause() {
        super.onPause()
        link?.game("OFF")
    }

    // ---------------- views ----------------

    inner class LookView(ctx: Context) : View(ctx) {
        private var pid = -1
        private var lx = 0f
        private var ly = 0f
        override fun onTouchEvent(e: MotionEvent): Boolean {
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                    if (pid == -1) {
                        val i = e.actionIndex
                        pid = e.getPointerId(i); lx = e.getX(i); ly = e.getY(i)
                    }
                }
                MotionEvent.ACTION_MOVE -> {
                    val i = e.findPointerIndex(pid)
                    if (i >= 0) {
                        val dx = e.getX(i) - lx; val dy = e.getY(i) - ly
                        lx = e.getX(i); ly = e.getY(i)
                        if (dx != 0f || dy != 0f) {
                            link?.game("L ${Math.round(dx * lookGain * 10f) / 10f} ${Math.round(dy * lookGain * 10f) / 10f}")
                        }
                    }
                }
                MotionEvent.ACTION_POINTER_UP -> {
                    if (e.getPointerId(e.actionIndex) == pid) { pid = -1; link?.game("L0") }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (pid != -1) { pid = -1; link?.game("L0") }
                }
            }
            return true
        }
    }

    inner class JoystickView(ctx: Context) : View(ctx) {
        private val base = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#22324A") }
        private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#3D5A80"); style = Paint.Style.STROKE; strokeWidth = 3f * resources.displayMetrics.density
        }
        private val knob = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#7FA8D9") }
        private var kx = 0f
        private var ky = 0f
        private var active = false
        private var lastSend = 0L
        private var lastVx = 0f
        private var lastVy = 0f

        override fun onDraw(c: Canvas) {
            val cx = width / 2f; val cy = height / 2f; val r = min(cx, cy)
            c.drawCircle(cx, cy, r * 0.98f, base); c.drawCircle(cx, cy, r * 0.98f, ring)
            c.drawCircle(cx + kx * r * 0.6f, cy + ky * r * 0.6f, r * 0.36f, knob)
        }

        private fun update(x: Float, y: Float, force: Boolean) {
            val cx = width / 2f; val cy = height / 2f; val r = min(cx, cy) * 0.75f
            var vx = (x - cx) / r; var vy = (y - cy) / r
            val m = hypot(vx, vy)
            if (m > 1f) { vx /= m; vy /= m }
            kx = vx; ky = vy; invalidate()
            val now = SystemClock.uptimeMillis()
            val changed = hypot(vx - lastVx, vy - lastVy) > 0.04f
            if (force || (changed && now - lastSend >= 25)) {
                lastSend = now; lastVx = vx; lastVy = vy
                link?.game("J ${Math.round(vx * 100f) / 100f} ${Math.round(vy * 100f) / 100f}")
            }
        }

        override fun onTouchEvent(e: MotionEvent): Boolean {
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { active = true; update(e.x, e.y, true) }
                MotionEvent.ACTION_MOVE -> if (active) update(e.x, e.y, false)
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    active = false; kx = 0f; ky = 0f; invalidate(); lastVx = 0f; lastVy = 0f
                    link?.game("J0")
                }
            }
            return true
        }
    }

    inner class PadButton(ctx: Context, private val id: String, private val label: String, private val color: String) : View(ctx) {
        private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
        private val txt = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE; textAlign = Paint.Align.CENTER; textSize = 13f * resources.displayMetrics.scaledDensity
            isFakeBoldText = true
        }
        private var down = false

        override fun onDraw(c: Canvas) {
            fill.color = Color.parseColor(color)
            fill.alpha = if (down) 255 else 190
            val r = min(width, height) / 2f
            c.drawCircle(width / 2f, height / 2f, r * (if (down) 0.92f else 0.98f), fill)
            c.drawText(label, width / 2f, height / 2f + txt.textSize / 3f, txt)
        }

        override fun onTouchEvent(e: MotionEvent): Boolean {
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    down = true; invalidate(); performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                    link?.game("B $id 1")
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    down = false; invalidate(); link?.game("B $id 0")
                }
            }
            return true
        }
    }
}
