package com.touchmouse

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.os.Handler
import android.os.Looper
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * One finger slides the cursor, tap clicks, two-finger tap right-clicks,
 * two fingers slide to scroll, hold a finger still for a moment to drag (or long-press).
 */
class TouchpadView(ctx: Context) : View(ctx) {
    var transport: Transport? = null
    var sensitivity = 1.4f
    var reverseScroll = false
    var onNoTransport: (() -> Unit)? = null

    private val slop = ViewConfiguration.get(ctx).scaledTouchSlop.toFloat()
    private val density = ctx.resources.displayMetrics.density
    private val ui = Handler(Looper.getMainLooper())

    private var downTime = 0L
    private var downX = 0f
    private var downY = 0f
    private var lastX = 0f
    private var lastY = 0f
    private var moved = false
    private var maxPointers = 1
    private var holding = false
    private var multi = false
    private var lastSX = 0f
    private var lastSY = 0f
    private var scrollTravel = 0f

    private val holdRunnable = Runnable {
        if (!moved && maxPointers == 1) {
            holding = true
            performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            transport?.press(Transport.LEFT)
            invalidate()
        }
    }

    private val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#1B2633") }
    private val bgHold = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#24405E") }
    private val textP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#7F93A8"); textAlign = Paint.Align.CENTER
        textSize = 14f * ctx.resources.displayMetrics.scaledDensity
    }
    private val rect = RectF()

    override fun onDraw(c: Canvas) {
        rect.set(0f, 0f, width.toFloat(), height.toFloat())
        val r = 18f * density
        c.drawRoundRect(rect, r, r, if (holding) bgHold else bg)
        val lines = if (holding) listOf("Dragging… lift your finger to drop") else listOf(
            "Slide one finger to move",
            "Tap to click · two-finger tap for right button",
            "Two fingers slide to scroll",
            "Hold still a moment, then slide, to drag"
        )
        val lh = textP.textSize * 1.6f
        var y = height / 2f - (lines.size - 1) * lh / 2f
        for (l in lines) { c.drawText(l, width / 2f, y, textP); y += lh }
    }

    private fun avgX(e: MotionEvent): Float { var s = 0f; for (i in 0 until e.pointerCount) s += e.getX(i); return s / e.pointerCount }
    private fun avgY(e: MotionEvent): Float { var s = 0f; for (i in 0 until e.pointerCount) s += e.getY(i); return s / e.pointerCount }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        val t = transport
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (t == null) onNoTransport?.invoke()
                downTime = e.eventTime
                downX = e.x; downY = e.y; lastX = e.x; lastY = e.y
                moved = false; maxPointers = 1; holding = false; multi = false; scrollTravel = 0f
                ui.postDelayed(holdRunnable, 380)
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                maxPointers = max(maxPointers, e.pointerCount)
                if (!holding) {
                    ui.removeCallbacks(holdRunnable)
                    multi = true
                    lastSX = avgX(e); lastSY = avgY(e)
                }
            }
            MotionEvent.ACTION_MOVE -> {
                if (multi) {
                    if (e.pointerCount >= 2) {
                        val ax = avgX(e); val ay = avgY(e)
                        val dx = ax - lastSX; val dy = ay - lastSY
                        lastSX = ax; lastSY = ay
                        scrollTravel += hypot(dx, dy)
                        if (scrollTravel > slop) moved = true
                        if (moved) {
                            val sgn = if (reverseScroll) -1f else 1f
                            t?.scroll(sgn * dx / density, sgn * dy / density)
                        }
                    }
                } else if (e.pointerCount == 1) {
                    val dx = e.x - lastX; val dy = e.y - lastY
                    lastX = e.x; lastY = e.y
                    if (!moved && hypot(e.x - downX, e.y - downY) > slop) {
                        moved = true
                        if (!holding) ui.removeCallbacks(holdRunnable)
                    }
                    if (moved) {
                        val speed = hypot(dx, dy) / density
                        val accel = 1f + min(speed / 14f, 1.6f)
                        t?.move(dx * sensitivity * accel, dy * sensitivity * accel)
                    }
                }
            }
            MotionEvent.ACTION_POINTER_UP -> {
                if (!multi && e.pointerCount > 1) {
                    // keep tracking the finger that stays down
                    val stay = if (e.actionIndex == 0) 1 else 0
                    lastX = e.getX(stay); lastY = e.getY(stay)
                }
            }
            MotionEvent.ACTION_UP -> {
                ui.removeCallbacks(holdRunnable)
                val dur = e.eventTime - downTime
                if (holding) {
                    holding = false
                    t?.release(Transport.LEFT)
                    invalidate()
                } else if (!moved && dur < 320) {
                    if (maxPointers >= 2) {
                        performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                        t?.click(Transport.RIGHT)
                    } else {
                        t?.click(Transport.LEFT)
                    }
                }
                multi = false
            }
            MotionEvent.ACTION_CANCEL -> {
                ui.removeCallbacks(holdRunnable)
                if (holding) { holding = false; t?.release(Transport.LEFT); invalidate() }
                multi = false
            }
        }
        return true
    }
}
