package com.zariep.pithgallery

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.GridView
import android.widget.ImageView
import android.widget.TextView

// Auto cleanup (delete files older than N days)
object Cleanup {
	class Rule(val days: Int, val ask: Boolean)

	private const val DAY = 24L * 3600 * 1000

	fun read(sp: SharedPreferences): MutableMap<String, Rule> {
		val m = HashMap<String, Rule>()
		for (s in sp.strSet(Prefs.CLEANUP)) {
			val p = s.split('\t')
			if (p.size == 3) m[p[0]] = Rule(p[1].toIntOrNull() ?: continue, p[2] == "1")
		}
		return m
	}

	fun write(sp: SharedPreferences, m: Map<String, Rule>) {
		sp.putSet(Prefs.CLEANUP, m.map { (d, r) -> d + "\t" + r.days + "\t" + (if (r.ask) "1" else "0") }.toSet())
	}

	fun run(a: Activity, ops: Ops, onDone: () -> Unit) {
		val sp = Prefs.sp(a)
		val rules = read(sp)
		if (rules.isEmpty()) return
		val pins = sp.strSet(Prefs.PINS)
		val unlisted = sp.strSet(Prefs.UNLISTED_DIRS)
		val now = System.currentTimeMillis()
		val direct = ArrayList<Item>()
		val ask = ArrayList<Item>()
		for (m in Index.items) {

			// ignored files
			if (m.hidden || Unlisted.has(unlisted, m)) continue
			val r = rules[m.dir] ?: continue
			if (m.path in pins || m.date > now - r.days * DAY) continue
			if (r.ask) ask.add(m) else direct.add(m)
		}
		if (ask.isEmpty()) {
			if (direct.isNotEmpty()) ops.delete(direct, done = onDone)
			return
		}
		confirm(a, ask) { yes ->
			val list = if (yes) direct + ask else direct
			if (list.isNotEmpty()) ops.delete(list, done = onDone)
		}
	}

	private fun confirm(a: Activity, items: List<Item>, result: (Boolean) -> Unit) {
		val d = a.resources.displayMetrics.density
		val grid = GridView(a)
		grid.numColumns = 4
		grid.horizontalSpacing = (2 * d).toInt()
		grid.verticalSpacing = (2 * d).toInt()
		val adapter = object : BaseAdapter() {
			override fun getCount() = items.size
			override fun getItem(p: Int) = items[p]
			override fun getItemId(p: Int) = p.toLong()
			override fun getView(p: Int, v: View?, parent: ViewGroup): View {
				val iv = (v as? ImageView) ?: ImageView(a).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
				val size = parent.width / 4
				iv.layoutParams = android.widget.AbsListView.LayoutParams(size, size)
				val self = this
				val b: Bitmap? = Thumbs.get(a, items[p], 128) { self.notifyDataSetChanged() }
				iv.setImageBitmap(b)
				return iv
			}
		}
		grid.adapter = adapter
		val box = android.widget.LinearLayout(a)
		box.orientation = android.widget.LinearLayout.VERTICAL
		val t = TextView(a)
		t.text = a.getString(R.string.cleanup_found, items.size)
		t.setPadding((20 * d).toInt(), (8 * d).toInt(), (20 * d).toInt(), (8 * d).toInt())
		box.addView(t)
		box.addView(grid, android.widget.LinearLayout.LayoutParams(-1, (260 * d).toInt()))
		AlertDialog.Builder(a).setTitle(R.string.cleanup_title_run).setView(box)
			.setPositiveButton(R.string.delete) { _, _ -> result(true) }
			.setNegativeButton(R.string.keep) { _, _ -> result(false) }
			.setOnCancelListener { result(false) }
			.show()
	}
}
