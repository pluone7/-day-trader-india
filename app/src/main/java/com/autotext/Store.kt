package com.autotext

import android.content.Context
import java.text.SimpleDateFormat
import java.util.*

class Store(ctx: Context) {
    private val p = ctx.applicationContext.getSharedPreferences("autotext", Context.MODE_PRIVATE)

    var message: String
        get() = p.getString("msg", "Hi, thanks for calling. I'll get back to you soon.")!!
        set(v) = p.edit().putString("msg", v).apply()
    var enabled: Boolean
        get() = p.getBoolean("on", false)
        set(v) = p.edit().putBoolean("on", v).apply()
    var lastCheck: Long
        get() = p.getLong("last", System.currentTimeMillis())
        set(v) = p.edit().putLong("last", v).apply()

    // WhatsApp batch settings
    var waMsg: String
        get() = p.getString("wa_msg", "Hi!")!!
        set(v) = p.edit().putString("wa_msg", v).apply()
    var waBatch: Int
        get() = p.getInt("wa_batch", 5)
        set(v) = p.edit().putInt("wa_batch", v.coerceIn(1, 50)).apply()
    var waCursor: Int
        get() = p.getInt("wa_cursor", 0)
        set(v) = p.edit().putInt("wa_cursor", v).apply()
    var countryCode: String
        get() = p.getString("wa_cc", "91")!!
        set(v) = p.edit().putString("wa_cc", v).apply()

    var waImage: String
        get() = p.getString("wa_img", "")!!
        set(v) = p.edit().putString("wa_img", v).apply()
    var waImageMime: String
        get() = p.getString("wa_img_mime", "image/*")!!
        set(v) = p.edit().putString("wa_img_mime", v).apply()

    var blocked: Set<String>
        get() = p.getStringSet("wa_blocked", emptySet())!!.toSet()
        set(v) = p.edit().putStringSet("wa_blocked", v.toSet()).apply()

    // Auto-reply (WhatsApp) settings
    var arCalls: Boolean
        get() = p.getBoolean("ar_calls", false)
        set(v) = p.edit().putBoolean("ar_calls", v).apply()
    var arMsgs: Boolean
        get() = p.getBoolean("ar_msgs", false)
        set(v) = p.edit().putBoolean("ar_msgs", v).apply()
    var arMsg: String
        get() = p.getString("ar_msg", "Hi, I'll get back to you soon.")!!
        set(v) = p.edit().putString("ar_msg", v).apply()
    var arImage: String
        get() = p.getString("ar_img", "")!!
        set(v) = p.edit().putString("ar_img", v).apply()
    var arImageMime: String
        get() = p.getString("ar_img_mime", "image/*")!!
        set(v) = p.edit().putString("ar_img_mime", v).apply()
    fun arSentToday(n: String): Boolean = p.getString("ar_" + key(n), "") == today()
    fun markArSent(n: String) = p.edit().putString("ar_" + key(n), today()).apply()

    var waGap: Boolean
        get() = p.getBoolean("wa_gap", false)
        set(v) = p.edit().putBoolean("wa_gap", v).apply()

    fun today(): String = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
    fun key(n: String): String = n.filter { it.isDigit() }.takeLast(10)

    fun alreadySentToday(n: String): Boolean = p.getString("s_" + key(n), "") == today()
    fun markSent(n: String) = p.edit().putString("s_" + key(n), today()).apply()

    fun log(line: String) {
        val t = SimpleDateFormat("dd MMM HH:mm", Locale.US).format(Date())
        val old = p.getString("log", "")!!.split("\n").filter { it.isNotBlank() }
        val all = (listOf("$t  $line") + old).take(40)
        p.edit().putString("log", all.joinToString("\n")).apply()
    }
    fun logText(): String = p.getString("log", "")!!
}
