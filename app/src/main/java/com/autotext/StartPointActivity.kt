package com.autotext

import android.app.Activity
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.widget.*

/** Tap a contact to make it the first one of the next batch. */
class StartPointActivity : Activity() {
    private lateinit var list: ListView
    private var all: List<Contact> = emptyList()
    private var shown: List<Pair<Int, Contact>> = emptyList()

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        all = ContactsRepo.loadAllowed(this)
        val pad = (12 * resources.displayMetrics.density).toInt()
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(pad, pad, pad, pad) }
        root.addView(TextView(this).apply { text = "Tap the contact the next batch should start from:" })
        val search = EditText(this).apply { hint = "Search contacts" }
        root.addView(search)
        list = ListView(this)
        root.addView(list, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)
        list.setOnItemClickListener { _, _, pos, _ ->
            val (idx, c) = shown[pos]
            Store(this).waCursor = idx
            Toast.makeText(this, "Next batch starts from ${c.name.ifBlank { c.number }}", Toast.LENGTH_SHORT).show()
            finish()
        }
        search.addTextChangedListener(object : TextWatcher {
            override fun afterTextChanged(s: Editable?) { show(s.toString()) }
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
        })
        if (all.isEmpty()) Toast.makeText(this, "Allow contacts first", Toast.LENGTH_LONG).show()
        show("")
    }

    private fun show(q: String) {
        val f = q.trim().lowercase()
        shown = all.withIndex().filter { (_, c) -> f.isEmpty() || c.name.lowercase().contains(f) || c.number.contains(f) }
            .map { it.index to it.value }
        list.adapter = ArrayAdapter(this, android.R.layout.simple_list_item_1,
            shown.map { (i, c) -> "${i + 1}. " + c.name.ifBlank { "?" } + "  " + c.number })
    }
}
