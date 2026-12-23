package com.touchmouse

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.view.GestureDetector
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import kotlin.math.abs

/** Reels / Shorts pad: swipe up = next video, swipe down = previous, tap = pause, double tap = like. */
class ShortsPadView(ctx: Context) : View(ctx) {
    var onReel: ((Reel) -> Unit)? = null
    var autoLine = ""
        set(v) { field = v; invalidate() }

    private val density = ctx.resources.displayMetrics.density
    private var downX = 0f
    private var downY = 0f
    private var swiped = false

    private val detector = GestureDetector(ctx, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent): Boolean = true
        override fun onSingleTapConfirmed(e: MotionEvent): Boolean { fire(Reel.PAUSE); return true }
        override fun onDoubleTap(e: MotionEvent): Boolean { fire(Reel.LIKE); return true }
    })

    private fun fire(r: Reel) {
        performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
        onReel?.invoke(r)
    }

    private val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#2A1B33") }
    private val textP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#C8A9D9"); textAlign = Paint.Align.CENTER
        textSize = 15f * ctx.resources.displayMetrics.scaledDensity
    }
    private val bigP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#FFFFFF"); textAlign = Paint.Align.CENTER
        textSize = 22f * ctx.resources.displayMetrics.scaledDensity; isFakeBoldText = true
    }
    private val rect = RectF()

    override fun onDraw(c: Canvas) {
        rect.set(0f, 0f, width.toFloat(), height.toFloat())
        val r = 18f * density
        c.drawRoundRect(rect, r, r, bg)
        val lh = textP.textSize * 1.7f
        var y = height / 2f - lh * 2f
        c.drawText("Reels and Shorts", width / 2f, y, bigP); y += lh * 1.3f
        for (l in listOf("Swipe up: next video", "Swipe down: previous video", "Tap: pause or play", "Double tap: like")) {
            c.drawText(l, width / 2f, y, textP); y += lh
        }
        if (autoLine.isNotEmpty()) { y += lh * 0.4f; c.drawText(autoLine, width / 2f, y, textP) }
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { downX = e.x; downY = e.y; swiped = false }
            MotionEvent.ACTION_MOVE -> {
                val dy = e.y - downY; val dx = e.x - downX
                if (!swiped && abs(dy) > 60f * density && abs(dy) > abs(dx)) {
                    swiped = true
                    fire(if (dy < 0) Reel.NEXT else Reel.PREV)
                }
            }
        }
        if (!swiped) detector.onTouchEvent(e)
        return true
    }
}
