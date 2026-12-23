package com.touchmouse

import android.util.Base64
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.SocketTimeoutException
import java.util.concurrent.Executors

/** Talks to the TouchMouse receiver (accessibility service) on the other phone over UDP. */
/** The Wi-Fi link in use, shared with the game-pad screen. */
object Link { @Volatile var wifi: WifiTransport? = null }

class WifiTransport(val target: InetAddress, private val pin: String) : Transport {
    override val label = "Wi-Fi"
    private val sock = DatagramSocket()
    private val exec = Executors.newSingleThreadExecutor()
    private var remX = 0f
    private var remY = 0f
    @Volatile private var closed = false

    private fun send(cmd: String) {
        if (closed) return
        exec.execute {
            try {
                val b = "$pin|$cmd".toByteArray(Charsets.UTF_8)
                sock.send(DatagramPacket(b, b.size, target, Proto.PORT))
            } catch (_: Exception) { }
        }
    }

    /** Blocking. Returns the receiver's answer ("OK|name|w|h" or "BADPIN"), or null if no answer. */
    fun ping(timeoutMs: Int = 1500): String? {
        if (closed) return null
        return try {
            val b = "$pin|H".toByteArray(Charsets.UTF_8)
            sock.soTimeout = timeoutMs
            sock.send(DatagramPacket(b, b.size, target, Proto.PORT))
            val buf = ByteArray(512)
            val deadline = System.currentTimeMillis() + timeoutMs
            while (System.currentTimeMillis() < deadline) {
                val p = DatagramPacket(buf, buf.size)
                sock.receive(p)
                val s = String(p.data, 0, p.length, Charsets.UTF_8)
                if (s.startsWith("OK|") || s == "BADPIN") return s
            }
            null
        } catch (_: SocketTimeoutException) { null } catch (_: Exception) { null }
    }

    override fun move(dx: Float, dy: Float) {
        remX += dx; remY += dy
        if (kotlin.math.abs(remX) < 0.5f && kotlin.math.abs(remY) < 0.5f) return
        val x = Math.round(remX * 10f) / 10f
        val y = Math.round(remY * 10f) / 10f
        remX -= x; remY -= y
        send("M $x $y")
    }

    override fun scroll(dxDp: Float, dyDp: Float) {
        send("S ${Math.round(dxDp * 10f) / 10f} ${Math.round(dyDp * 10f) / 10f}")
    }

    override fun press(button: Int) { if (button == Transport.LEFT) send("D") }
    override fun release(button: Int) { if (button == Transport.LEFT) send("U") else send("C R") }
    override fun click(button: Int) { send(if (button == Transport.RIGHT) "C R" else "C L") }

    override fun typeText(text: String) {
        if (text.isEmpty()) return
        send("T " + Base64.encodeToString(text.toByteArray(Charsets.UTF_8), Base64.NO_WRAP))
    }

    override fun key(k: Key) {
        send("K " + when (k) {
            Key.BACK -> "BACK"; Key.HOME -> "HOME"; Key.RECENTS -> "RECENTS"
            Key.NOTIFICATIONS -> "NOTIF"; Key.BACKSPACE -> "BKSP"; Key.ENTER -> "ENTER"
        })
    }

    override fun reel(a: Reel) { send("R " + a.name) }

    /** Game-pad command for the receiver (see MouseAccessibilityService.game). */
    fun game(cmd: String) { send("G $cmd") }

    /** Ask the receiver to swipe to the next Reel/Short by itself when a video ends. */
    fun autoEnd(on: Boolean) { send(if (on) "A 1" else "A 0") }

    override fun close() {
        closed = true
        exec.execute { try { sock.close() } catch (_: Exception) { } }
        exec.shutdown()
    }

    companion object {
        /** Blocking. Finds receivers on the local network. Returns name to address. */
        fun discover(timeoutMs: Int = 1800): List<Pair<String, InetAddress>> {
            val found = LinkedHashMap<String, Pair<String, InetAddress>>()
            try {
                DatagramSocket().use { s ->
                    s.broadcast = true
                    s.soTimeout = 300
                    val msg = Proto.DISCOVER.toByteArray()
                    val addrs = NetUtil.broadcastAddrs()
                    val end = System.currentTimeMillis() + timeoutMs
                    var nextSend = 0L
                    val buf = ByteArray(512)
                    while (System.currentTimeMillis() < end) {
                        if (System.currentTimeMillis() >= nextSend) {
                            for (a in addrs) {
                                try { s.send(DatagramPacket(msg, msg.size, a, Proto.PORT)) } catch (_: Exception) { }
                            }
                            nextSend = System.currentTimeMillis() + 600
                        }
                        try {
                            val p = DatagramPacket(buf, buf.size)
                            s.receive(p)
                            val txt = String(p.data, 0, p.length, Charsets.UTF_8)
                            if (txt.startsWith(Proto.HERE + "|")) {
                                val name = txt.substring(Proto.HERE.length + 1)
                                val ip = p.address.hostAddress ?: continue
                                found[ip] = name to p.address
                            }
                        } catch (_: SocketTimeoutException) { }
                    }
                }
            } catch (_: Exception) { }
            return found.values.toList()
        }
    }
}
