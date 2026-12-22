package com.zariep.pithgallery

import android.app.Activity
import android.app.AlertDialog
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.view.KeyEvent
import android.view.View
import android.view.ViewTreeObserver
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import com.zariep.pithlib.theme.PithTheme

class FolderGrid(private val a: Activity, private val ticking: Boolean) : GalleryView.Host {

	private val sp = Prefs.sp(a)
	private val pal = PithTheme(sp).resolve(a)
	private val d = a.resources.displayMetrics.density
	private val grid = GalleryView(a)
	private val crumb = TextView(a)
	private val newFolder = TextView(a)
	private val stack = ArrayList<String>() // folders opened
	private var showHidden = sp.getBoolean(Prefs.SHOW_HIDDEN, false)
	private var waitingGrant = false
	private val ticked = sp.strSet(Prefs.UNLISTED_DIRS) // working copy, saved on OK
	private lateinit var dialog: AlertDialog
	private var onPick: (String) -> Unit = {}

	private val current: String? get() = stack.lastOrNull()

	// Move / copy destination
	fun pick(title: Int, positive: Int, onPick: (String) -> Unit) {
		this.onPick = onPick
		show(title, positive) { current?.let(onPick) }
	}

	// Ticked = unlisted
	fun manageUnlisted() = show(R.string.s_manage_unlisted, android.R.string.ok) {
		sp.putSet(Prefs.UNLISTED_DIRS, ticked)
		App.dirty = true
	}

	private fun show(title: Int, positive: Int, onOk: () -> Unit) {
		Index.ensure(a)
		val pad = (16 * d).toInt()

		crumb.textSize = 16f
		crumb.setTextColor(pal.fg)
		crumb.setSingleLine()
		crumb.ellipsize = TextUtils.TruncateAt.START
		crumb.setPadding(pad, pad / 2, pad, pad / 2)
		crumb.setOnClickListener { up() }

		newFolder.setText(R.string.new_folder)
		newFolder.setTextColor(pal.accent)
		newFolder.setPadding(pad, pad / 2, pad, pad / 2)
		newFolder.setOnClickListener { askNewFolder() }

		val header = LinearLayout(a)
		header.setBackgroundColor(pal.bg2)
		header.addView(crumb, LinearLayout.LayoutParams(0, -2, 1f))
		header.addView(newFolder, LinearLayout.LayoutParams(-2, -2))

		grid.colors = pal
		grid.host = this
		grid.picking = true
		grid.ticks = ticking
		grid.colsD = sp.getInt(Prefs.COLS_DIR, 2)
		grid.colsP = sp.getInt(Prefs.COLS_PIC, 4)

		val box = LinearLayout(a)
		box.orientation = LinearLayout.VERTICAL
		box.addView(header, LinearLayout.LayoutParams(-1, -2))
		box.addView(grid, LinearLayout.LayoutParams(-1, (a.resources.displayMetrics.heightPixels * 0.55f).toInt()))

		dialog = AlertDialog.Builder(a).setTitle(title).setView(box)
			.setPositiveButton(positive) { _, _ -> onOk() }
			.setNegativeButton(android.R.string.cancel, null)
			.setNeutralButton(R.string.show_hidden, null) // listener set after show()
			.create()

		// back goes up one folder first
		dialog.setOnKeyListener { _, code, e ->
			if (code != KeyEvent.KEYCODE_BACK || stack.isEmpty()) false
			else { if (e.action == KeyEvent.ACTION_UP) up(); true }
		}
		if (Build.VERSION.SDK_INT >= 33) {
			dialog.onBackInvokedDispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT,
				OnBackInvokedCallback { if (stack.isEmpty()) dialog.dismiss() else up() })
		}
		dialog.show()
		dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener { toggleHidden() }

		// reload once the system folder picker returns
		box.viewTreeObserver.addOnWindowFocusChangeListener(ViewTreeObserver.OnWindowFocusChangeListener { focus ->
			if (focus && waitingGrant) { waitingGrant = false; reload() }
		})
		render()
	}

	private fun toggleHidden() {
		showHidden = !showHidden
		if (showHidden && Saf.trees(a).isEmpty()) {
			waitingGrant = true
			Toast.makeText(a, R.string.grant_hidden_folder, Toast.LENGTH_LONG).show()
			Saf.request(a, current)
		}
		render()
	}

	private fun reload() {
		val app = a.applicationContext
		val ui = Handler(Looper.getMainLooper())
		Thread {
			Index.load(app)
			ui.post { if (dialog.isShowing) render() }
		}.start()
	}

	private fun open(dir: String) { stack.add(dir); render(); grid.scrollToStart() }

	private fun up() {
		if (stack.isEmpty()) return
		stack.removeAt(stack.size - 1)
		render()
		grid.scrollToStart()
	}

	private fun askNewFolder() {
		val parent = current ?: (Index.primary + "/Pictures")
		Dialogs.input(a, R.string.new_folder_title, "") { name ->
			dialog.dismiss()
			onPick("$parent/$name")
		}
	}

	private fun render() {
		val dir = current
		val unlisted = sp.strSet(Prefs.UNLISTED_DIRS)
		val o = Opts(if (dir == null) Prefs.MODE_FOLDERS else Prefs.MODE_SUB, false, showHidden, ticking || showHidden, // one button reveals both
			if (ticking) emptySet() else unlisted, emptySet(), "", "")
		var cells = Browse.build(Index.items, Node(dir, ""), o).cells
		if (ticking && dir == null) cells = withSavedEntries(cells)
		grid.emptyText = if (cells.isEmpty()) a.getString(R.string.empty) else ""
		grid.cells = cells
		markTicks()

		crumb.text = if (dir == null) a.getString(R.string.root_name) else "‹ " + dir.removePrefix(Index.primary + "/")
		// a new folder cannot be created inside a hidden one
		newFolder.visibility = if (!ticking && (dir == null || !Ops.isHiddenDir(dir))) View.VISIBLE else View.GONE
		if (!ticking) dialog.getButton(AlertDialog.BUTTON_POSITIVE).isEnabled = dir != null
		val label = a.getString(R.string.show_hidden)
		dialog.getButton(AlertDialog.BUTTON_NEUTRAL).text = if (showHidden) "✓ $label" else label
	}

	// Unlisted entries with no tile of their own
	private fun withSavedEntries(cells: List<Cell>): List<Cell> {
		val dirs = ArrayList(cells)
		val files = ArrayList<Cell>()
		val shown = cells.mapTo(HashSet()) { it.dir }
		for (e in ticked) {
			val p = e.removeSuffix("/")
			if (p in shown) continue
			if (!showHidden && p.split('/').any { it.startsWith(".") }) continue
			val file = Index.items.firstOrNull { it.path == p }
			if (file != null) {
				if (showHidden || !file.hidden) files.add(Cell(T_PIC, p, file.name, file))
				continue
			}
			val inside = Index.items.filter { it.dir == p || it.dir.startsWith("$p/") }
			if (!showHidden && inside.isNotEmpty() && inside.all { it.hidden }) continue
			shown.add(p)
			dirs.add(Cell(T_DIR, "d:$p", p.substringAfterLast('/'), inside.firstOrNull(), inside.size, p, e.endsWith("/")))
		}
		return dirs + files
	}

	// ticks //

	private fun coveredBy(cell: Cell): String? =
		if (cell.type == T_DIR) ticked.firstOrNull {
			it == cell.dir || (it.endsWith("/") && (cell.dir + "/").startsWith(it))
		} else cell.item?.let { m -> ticked.firstOrNull { Unlisted.covers(it, m) } }

	private fun markTicks() {
		if (!ticking) return
		grid.selected.clear()
		for (c in grid.cells) {
			if (coveredBy(c) != null) grid.selected.add(c.key)
		}
		grid.invalidate()
	}

	private fun toggle(cell: Cell) {
		val own = if (cell.type == T_DIR) listOf(cell.dir, cell.dir + "/") else listOf(cell.key)
		var removed = false
		for (e in own) {
			if (ticked.remove(e)) removed = true
		}
		val other = coveredBy(cell)
		if (other != null) {
			// unlisted through a parent folder
			Toast.makeText(a, other.removePrefix(Index.primary + "/"), Toast.LENGTH_SHORT).show()
		} else if (!removed) {
			ticked.add(if (cell.type != T_DIR) cell.key else if (cell.rec) cell.dir + "/" else cell.dir)
		}
		markTicks()
	}

	// grid callbacks //

	override fun onCellClick(cell: Cell, index: Int) {
		if (ticking) toggle(cell) else if (cell.type == T_DIR) open(cell.dir)
	}

	override fun onCellLongPress(cell: Cell) { if (cell.type == T_DIR) open(cell.dir) }

	override fun onSelectionChanged() {}
	override fun onColsChanged(pictures: Boolean, n: Int) {}
	override fun onEmptyClick() {}
}
