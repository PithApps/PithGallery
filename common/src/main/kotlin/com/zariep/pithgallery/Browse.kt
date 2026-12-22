package com.zariep.pithgallery

import java.text.DateFormatSymbols
import java.util.Calendar

const val T_YEAR = 0
const val T_MONTH = 1
const val T_DIR = 2
const val T_PIC = 3

class Cell(
	val type: Int, val key: String, val label: String,
	val item: Item? = null, val count: Int = 0, val dir: String = "", val rec: Boolean = false
) {
	@JvmField var ell: CharSequence? = null // ellipsized label
}

// A page of the breadcrumb
class Node(val dir: String?, val label: String)

class Opts(
	val mode: String, val dates: Boolean, val showHidden: Boolean, val showUnlisted: Boolean,
	val unlisted: Set<String>, val pins: Set<String>,
	val query: String, val pinLabel: String
)

class Built(val cells: List<Cell>, val pics: List<Item>)

object Browse {
	private class Agg(val cover: Item) { var n = 0 }

	private fun match(s: String, toks: List<String>): Boolean {
		val l = s.lowercase()
		return toks.all { l.contains(it) }
	}

	fun build(all: List<Item>, node: Node, o: Opts): Built {
		val toks = o.query.lowercase().split(' ', '\t').filter { it.isNotEmpty() }
		val searching = toks.isNotEmpty()
		val vis = ArrayList<Item>(all.size)
		for (m in all) {
			if (!o.showHidden && m.hidden) continue
			if (!o.showUnlisted && Unlisted.has(o.unlisted, m)) continue
			vis.add(m)
		}

		val dirCells = ArrayList<Cell>()
		var direct: List<Item>
		when {
			o.mode == Prefs.MODE_ALL && node.dir == null -> direct = vis
			o.mode == Prefs.MODE_FOLDERS && node.dir == null -> {
				dirCells += folderCells(vis, toks)
				direct = if (searching) vis else emptyList()
			}
			o.mode == Prefs.MODE_SUB -> {
				val (dc, dp) = children(vis, node.dir)
				dirCells += if (searching) dc.filter { match(it.label, toks) } else dc
				direct = dp
			}
			else -> direct = vis.filter { it.dir == node.dir }
		}
		if (searching) direct = direct.filter { match(it.name, toks) }

		val cells = ArrayList<Cell>(dirCells.size + direct.size + 64)
		cells.addAll(dirCells)

		val pics: List<Item>
		if (node.dir != null && o.pins.isNotEmpty()) {
			val pinned = direct.filter { it.path in o.pins }
			val rest = direct.filter { it.path !in o.pins }
			if (pinned.isNotEmpty()) {
				if (o.dates) cells.add(Cell(T_MONTH, "pins", o.pinLabel))
				for (p in pinned) {
					cells.add(Cell(T_PIC, p.path, p.name, p))
				}
			}
			addPics(cells, rest, o.dates)
			pics = pinned + rest
		} else {
			addPics(cells, direct, o.dates)
			pics = direct
		}
		return Built(cells, pics)
	}

	private fun folderCells(vis: List<Item>, toks: List<String>): List<Cell> {
		val m = LinkedHashMap<String, Agg>() // insertion order = newest item first = last modified
		for (x in vis) m.getOrPut(x.dir) { Agg(x) }.n++
		val out = ArrayList<Cell>()
		for ((d, a) in m) {
			val name = d.substringAfterLast('/')
			if (toks.isEmpty() || match(name, toks)) out.add(Cell(T_DIR, "d:$d", name, a.cover, a.n, d, false))
		}
		return out
	}

	private fun volRoot(d: String): String {
		val p = d.split('/')
		return if (p.size >= 3 && p[1] == "storage") "/storage/" + p[2] else d
	}

	// Sub folders of [base]
	private fun children(vis: List<Item>, base: String?): Pair<List<Cell>, List<Item>> {
		val prim = Index.primary
		val map = HashMap<String, Agg>()
		val direct = ArrayList<Item>()
		for (x in vis) {
			val d = x.dir
			val key: String
			if (base == null) {
				if (d == prim) { direct.add(x); continue }
				key = if (d.startsWith("$prim/")) prim + "/" + d.substring(prim.length + 1).substringBefore('/')
				else volRoot(d)
			} else {
				if (d == base) { direct.add(x); continue }
				if (!d.startsWith("$base/")) continue
				key = base + "/" + d.substring(base.length + 1).substringBefore('/')
			}
			map.getOrPut(key) { Agg(x) }.n++
		}
		// pass folders that only lead to another one
		val common = HashMap<String, String>()
		for (x in vis) {
			var k = x.dir
			// walk up to the child that holds this item
			while (k !in map && k.contains('/')) k = k.substringBeforeLast('/')
			if (k !in map) continue
			var c = common[k] ?: x.dir
			while (x.dir != c && !x.dir.startsWith("$c/")) c = c.substringBeforeLast('/')
			common[k] = c
		}
		val cells = map.entries
			.map { (k, a) -> val to = common[k] ?: k;
			Cell(T_DIR, "d:$to", to.substringAfterLast('/'), a.cover, a.n, to, true) }
			.sortedBy { it.label.lowercase() }
		return Pair(cells, direct)
	}

	private fun addPics(out: ArrayList<Cell>, list: List<Item>, dates: Boolean) {
		if (!dates) {
			for (p in list) {
				out.add(Cell(T_PIC, p.path, p.name, p))
			}
			return
		}
		val cal = Calendar.getInstance()
		val months = DateFormatSymbols.getInstance().months
		var ly = -1
		var lm = -1
		for (p in list) {
			cal.timeInMillis = p.date
			val y = cal.get(Calendar.YEAR)
			val m = cal.get(Calendar.MONTH)
			if (y != ly) {
				out.add(Cell(T_YEAR, "y$y", y.toString()))
				out.add(Cell(T_MONTH, "m$y-$m", months[m]))
				ly = y
				lm = m
			} else if (m != lm) {
				out.add(Cell(T_MONTH, "m$y-$m", months[m]))
				lm = m
			}
			out.add(Cell(T_PIC, p.path, p.name, p))
		}
	}
}
