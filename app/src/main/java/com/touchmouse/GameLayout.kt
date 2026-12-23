package com.touchmouse

import android.content.Context

/** The game controls the receiver presses, with default spots as fractions of a landscape screen. */
object GameLayout {
    data class Control(val id: String, val label: String, val fx: Float, val fy: Float)

    val CONTROLS = listOf(
        Control("joy", "Move", 0.16f, 0.68f),
        Control("look", "Look", 0.62f, 0.40f),
        Control("fire", "Fire", 0.86f, 0.60f),
        Control("fire2", "Fire L", 0.08f, 0.40f),
        Control("aim", "Aim", 0.94f, 0.45f),
        Control("jump", "Jump", 0.93f, 0.71f),
        Control("crouch", "Crouch", 0.86f, 0.90f),
        Control("prone", "Prone", 0.95f, 0.91f),
        Control("reload", "Reload", 0.78f, 0.86f)
    )

    fun idOf(name: String): Int = 10 + CONTROLS.indexOfFirst { it.id == name }.coerceAtLeast(0)

    fun get(c: Context, id: String): Pair<Float, Float> {
        val d = CONTROLS.first { it.id == id }
        val s = Prefs.str(c, "gp_$id")
        val parts = s.split(",")
        if (parts.size == 2) {
            val x = parts[0].toFloatOrNull(); val y = parts[1].toFloatOrNull()
            if (x != null && y != null) return x to y
        }
        return d.fx to d.fy
    }

    fun put(c: Context, id: String, fx: Float, fy: Float) {
        Prefs.putStr(c, "gp_$id", "$fx,$fy")
    }

    fun reset(c: Context) { for (k in CONTROLS) Prefs.putStr(c, "gp_${k.id}", "") }
}
