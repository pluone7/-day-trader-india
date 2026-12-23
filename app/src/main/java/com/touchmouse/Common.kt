package com.touchmouse

import android.content.Context
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface
import kotlin.random.Random

object Proto {
    const val PORT = 50505
    const val DISCOVER = "TMDISCOVER"
    const val HERE = "TMHERE"
}

object Prefs {
    private fun sp(c: Context) = c.getSharedPreferences("touchmouse", Context.MODE_PRIVATE)
    fun str(c: Context, k: String, d: String = ""): String = sp(c).getString(k, d) ?: d
    fun putStr(c: Context, k: String, v: String) { sp(c).edit().putString(k, v).apply() }
    fun int(c: Context, k: String, d: Int): Int = sp(c).getInt(k, d)
    fun putInt(c: Context, k: String, v: Int) { sp(c).edit().putInt(k, v).apply() }
    fun bool(c: Context, k: String, d: Boolean = false): Boolean = sp(c).getBoolean(k, d)
    fun putBool(c: Context, k: String, v: Boolean) { sp(c).edit().putBoolean(k, v).apply() }

    fun pin(c: Context): String {
        var p = str(c, "pin")
        if (p.length != 4) { p = newPin(c) }
        return p
    }
    fun newPin(c: Context): String {
        val p = String.format(java.util.Locale.US, "%04d", Random.nextInt(0, 10000))
        putStr(c, "pin", p)
        return p
    }
}

object NetUtil {
    /** IPv4 addresses of this phone on Wi-Fi, hotspot or other local networks. */
    fun localIPv4(): List<String> {
        val out = ArrayList<String>()
        try {
            for (ni in NetworkInterface.getNetworkInterfaces()) {
                if (!ni.isUp || ni.isLoopback) continue
                for (a in ni.inetAddresses) {
                    if (a is Inet4Address && !a.isLoopbackAddress) out.add("${a.hostAddress}  (${ni.name})")
                }
            }
        } catch (_: Exception) { }
        return out
    }

    fun broadcastAddrs(): List<InetAddress> {
        val out = LinkedHashSet<InetAddress>()
        try {
            for (ni in NetworkInterface.getNetworkInterfaces()) {
                if (!ni.isUp || ni.isLoopback) continue
                for (ia in ni.interfaceAddresses) {
                    val b = ia.broadcast
                    if (b != null) out.add(b)
                }
            }
        } catch (_: Exception) { }
        try { out.add(InetAddress.getByName("255.255.255.255")) } catch (_: Exception) { }
        return out.toList()
    }
}

enum class Key { BACK, HOME, RECENTS, NOTIFICATIONS, BACKSPACE, ENTER }

/** Short-video actions for Instagram Reels and YouTube Shorts. */
enum class Reel { NEXT, PREV, LIKE, PAUSE }

/** What the touchpad drives: a Bluetooth mouse link or a Wi-Fi link to the receiver app. */
interface Transport {
    val label: String
    /** Cursor movement in pixels. */
    fun move(dx: Float, dy: Float)
    /** Scroll by finger movement in dp, content follows the finger. */
    fun scroll(dxDp: Float, dyDp: Float)
    fun press(button: Int)
    fun release(button: Int)
    fun click(button: Int)
    fun typeText(text: String)
    fun key(k: Key)
    fun reel(a: Reel)
    fun close()

    companion object {
        const val LEFT = 1
        const val RIGHT = 2
    }
}
