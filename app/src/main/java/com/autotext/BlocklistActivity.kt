package com.autotext

import android.app.Activity
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.widget.*

/** Tick the contacts that must never receive the batch message. */
class BlocklistActivity : Activity() {
    private lateinit var store: Store
    private lateinit var list: ListView
    private var all: List<Contact> = emptyList()
    private var shown: List<Contact> = emptyList()
    private lateinit var blocked: MutableSet<String>
    private lateinit var count: TextView

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        store = Store(this)
        blocked = store.blocked.toMutableSet()
        all = ContactsRepo.load(this)
        val pad = (12 * resources.displayMetrics.density).toInt()
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(pad, pad, pad, pad) }
        count = TextView(this)
        root.addView(count)
        val search = EditText(this).apply { hint = "Search contacts" }
        root.addView(search)
        list = ListView(this).apply { choiceMode = ListView.CHOICE_MODE_MULTIPLE }
        root.addView(list, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)

        list.setOnItemClickListener { _, _, pos, _ ->
            val k = ContactsRepo.key(shown[pos].number)
            if (list.isItemChecked(pos)) blocked.add(k) else blocked.remove(k)
            store.blocked = blocked
            updateCount()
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
        shown = all.filter { f.isEmpty() || it.name.lowercase().contains(f) || it.number.contains(f) }
        list.adapter = ArrayAdapter(this, android.R.layout.simple_list_item_multiple_choice,
            shown.map { (it.name.ifBlank { "?" }) + "  " + it.number })
        shown.forEachIndexed { i, c -> list.setItemChecked(i, ContactsRepo.key(c.number) in blocked) }
        updateCount()
    }

    private fun updateCount() { count.text = "Ticked contacts are never sent to (${blocked.size} blocked)" }
}
