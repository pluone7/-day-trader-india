package com.touchmouse

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

object Ui {
    const val BG = "#10161F"
    const val CARD = "#1B2633"
    const val ACCENT = "#3D7BD9"

    fun dp(c: Context, v: Float): Int = (v * c.resources.displayMetrics.density + 0.5f).toInt()

    fun rounded(color: String, radiusPx: Float): GradientDrawable =
        GradientDrawable().apply { setColor(Color.parseColor(color)); cornerRadius = radiusPx }

    fun button(c: Context, text: String, color: String = CARD, onClick: (() -> Unit)? = null): Button =
        Button(c).apply {
            this.text = text
            isAllCaps = false
            setTextColor(Color.WHITE)
            textSize = 15f
            background = rounded(color, dp(c, 12f).toFloat())
            stateListAnimator = null
            minHeight = dp(c, 46f)
            minimumHeight = dp(c, 46f)
            if (onClick != null) setOnClickListener { onClick() }
        }

    fun text(c: Context, s: String, size: Float = 14f, color: String = "#C9D4E0"): TextView =
        TextView(c).apply { text = s; textSize = size; setTextColor(Color.parseColor(color)) }

    fun row(c: Context, vararg views: View, weights: Boolean = true): LinearLayout =
        LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            for ((i, v) in views.withIndex()) {
                val lp = if (weights) LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                         else LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                if (i > 0) lp.leftMargin = dp(c, 6f)
                addView(v, lp)
            }
        }

    fun column(c: Context): LinearLayout = LinearLayout(c).apply {
        orientation = LinearLayout.VERTICAL
        setBackgroundColor(Color.parseColor(BG))
        val p = dp(c, 12f)
        setPadding(p, p, p, p)
    }

    fun gap(c: Context, h: Float = 8f): View = View(c).apply {
        layoutParams = LinearLayout.LayoutParams(1, dp(c, h))
    }
}
