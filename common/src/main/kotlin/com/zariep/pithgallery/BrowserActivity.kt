package com.zariep.pithgallery

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Menu
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.Toast
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import com.zariep.pithlib.theme.AboutDialog
import com.zariep.pithlib.theme.FloatingSelMenu
import com.zariep.pithlib.theme.ThemedActivity

const val SOURCE_URL = "https://github.com/pithapps/pithgallery"
const val DONATE_URL = "https://ko-fi.com/itszariep"

// The folder / picture grid shared by both apps
abstract class BrowserActivity : ThemedActivity(), GalleryView.Host {

	private companion object {
		// Scroll position of each visited page
		val positions = HashMap<String, GalleryView.Position>()
	}
	private var shownKey: String? = null // page currently in the grid

	protected lateinit var sp: SharedPreferences
	private val pal get() = p
	override val prefs: SharedPreferences get() = Prefs.sp(this)
	protected lateinit var grid: GalleryView
	protected lateinit var bar: TopBar
	protected lateinit var ops: Ops
	private lateinit var selMenu: FloatingSelMenu
	private val ui = Handler(Looper.getMainLooper())

	protected var mode = Prefs.MODE_FOLDERS
	protected var dates = false
	protected var showHidden = false
	protected var showUnlisted = false
	protected var query = ""
	private val path = ArrayList<Node>()
	private var index = 0
	private var built: Built? = null
	private var gen = 0
	private var askedPerm = false
	protected var retry: (() -> Unit)? = null // what to do once folder access is granted
	private var insetB = 0
	private var insetR = 0

	// what each app defines //

	protected abstract val rootName: Int
	protected abstract val emptyMessage: Int
	protected abstract val grantMessage: Int
	protected abstract val helpMessage: Int
	protected abstract val aboutMessage: Int
	protected abstract val aboutLicense: Int
	protected abstract val columnsTitle: Int
	protected abstract val settingsScreen: Class<*>
	protected abstract val readPerm: String // the one that must be granted
	protected abstract val allPerms: Array<String>

	protected open fun startMode(): String = sp.getString(Prefs.VIEW_MODE, Prefs.MODE_FOLDERS) ?: Prefs.MODE_FOLDERS
	protected open val hasCamera: Boolean get() = false
	protected open val animGif: Boolean get() = false
	protected abstract fun options(node: Node): Opts
	protected open fun source(all: List<Item>): List<Item> = all
	protected open fun selectable(m: Item): Boolean = showHidden || !m.hidden
	protected open fun addSelectionActions(menu: FloatingSelMenu) {}
	protected open fun addMenuItems(menu: Menu, folder: Boolean) {}
	protected open fun onMenuItem(id: Int): Boolean = false
	protected abstract fun pickGroup(folder: Boolean)
	protected abstract fun pickDestination(move: Boolean, onPick: (String) -> Unit)
	protected abstract fun openItem(m: Item, shown: List<Item>)
	protected open fun onShown(permitted: Boolean) {}


	// lifecycle //

	override fun onCreate(state: Bundle?) {
		super.onCreate(state)
		sp = prefs
		AppIcons.ensure()

		mode = state?.getString("mode") ?: startMode()
		dates = sp.getBoolean(Prefs.AS_DATES, false)
		showHidden = state?.getBoolean("hidden") ?: sp.getBoolean(Prefs.SHOW_HIDDEN, false)
		showUnlisted = state?.getBoolean("unlisted") ?: false
		val dirs = state?.getStringArrayList("pd")
		val labels = state?.getStringArrayList("pl")
		if (dirs != null && labels != null && dirs.isNotEmpty()) {
			for (i in dirs.indices){
				path.add(Node(dirs[i].ifEmpty { null }, labels[i]))
			}
			index = (state.getInt("pi")).coerceIn(0, path.size - 1)
		} else path.add(Node(null, getString(rootName)))
		ops = Ops(this)

		buildUi()
		if (Build.VERSION.SDK_INT >= 33) {
			onBackInvokedDispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, OnBackInvokedCallback { handleBack() })
		}
	}

	override fun onSaveInstanceState(out: Bundle) {
		super.onSaveInstanceState(out)
		out.putString("mode", mode)
		out.putBoolean("hidden", showHidden)
		out.putBoolean("unlisted", showUnlisted)
		out.putStringArrayList("pd", ArrayList(path.map { it.dir ?: "" }))
		out.putStringArrayList("pl", ArrayList(path.map { it.label }))
		out.putInt("pi", index)
		savePosition() // survives rotation and theme changes
	}

	override fun onDestroy() {
		if (isFinishing) positions.clear()
		super.onDestroy()
	}

	private fun savePosition() {
		val key = shownKey ?: return
		val pos = grid.position()
		if (pos == null) positions.remove(key) else positions[key] = pos
	}

	override fun onResume() {
		super.onResume()
		grid.horizontal = sp.getString(Prefs.SCROLL, "vertical") == "horizontal"
		grid.colsP = sp.getInt(Prefs.COLS_PIC, 4)
		grid.colsD = sp.getInt(Prefs.COLS_DIR, 2)
		grid.animGif = animGif
		updateBar()
		if (!hasPerm() && !askedPerm) { askedPerm = true; askPerm() }
		refresh(App.dirty)
	}

	override fun onTrimMemory(level: Int) {
		super.onTrimMemory(level)
		if (level >= TRIM_MEMORY_BACKGROUND) Thumbs.clear()
	}

	@Deprecated("Replaced by the back callback on API 33+")
	override fun onBackPressed() = handleBack()

	private fun handleBack() {
		when {
			selMenu.dismiss() -> {}
			grid.hasSelection() -> grid.clearSelection()
			bar.searching -> stopSearch()
			index > 0 -> go(index - 1)
			else -> finish()
		}
	}

	// UI //

	private fun buildUi() {
		val root = FrameLayout(this)
		root.setBackgroundColor(pal.bg)
		val col = LinearLayout(this)
		col.orientation = LinearLayout.VERTICAL
		bar = TopBar(this, pal)
		grid = GalleryView(this)
		grid.colors = pal
		grid.host = this
		col.addView(bar, LinearLayout.LayoutParams(-1, -2))
		col.addView(grid, LinearLayout.LayoutParams(-1, 0, 1f))
		root.addView(col, FrameLayout.LayoutParams(-1, -1))

		bar.onCrumb = { go(it) }
		bar.onLeft = { onLeft() }
		bar.onQuery = { query = it; refresh(false, true) }
		bar.more.setOnClickListener { showMenu() }

		selMenu = FloatingSelMenu(this, root, pal)
		buildSelectionMenu()
		setContentView(root)
		applyInsets(root, 0, 0, 0, 0)
	}

	private fun buildSelectionMenu() = with(selMenu) {
		item(R.string.sel_all, reopen = true) { grid.selectAll() }
		item(R.string.sel_reverse, reopen = true) { grid.reverseSelection() }
		item(R.string.copy) { copyMove(false) }
		item(R.string.move) { copyMove(true) }
		item(R.string.delete) { deleteSel() }
		separator()
		item(R.string.share) { Apps.share(this@BrowserActivity, selectedItems()) }
		addSelectionActions(this)
	}

	private fun applyInsets(root: View, l: Int, t: Int, r: Int, b: Int) {
		bar.setPadding(l, t, r, 0)
		grid.setPadding(l, 0, r, b)
		grid.cells = grid.cells
		insetB = b
		insetR = r
		selMenu.setInsets(t, r, b)
	}

	override fun onInsets(root: View, l: Int, t: Int, r: Int, b: Int) = applyInsets(root, l, t, r, b)

	private fun leftMode() = when {
		index > 0 -> TopBar.BACK
		hasCamera -> TopBar.CAMERA
		else -> TopBar.NONE
	}

	private fun updateBar() {
		if (bar.searching) return
		bar.setLeftMode(leftMode())
		bar.setCrumbs(path.map { it.label }, index)
	}

	private fun onLeft() {
		if (bar.searching) stopSearch()
		else if (index > 0) go(index - 1)
		else try { startActivity(Intent(android.provider.MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA)) }
		catch (_: Exception) { Toast.makeText(this, R.string.no_app, Toast.LENGTH_SHORT).show() }
	}

	// navigation //

	private fun go(i: Int) {
		if (i == index) return
		savePosition()
		grid.clearSelection()
		if (bar.searching) stopSearch(false)
		index = i
		updateBar()
		refresh(false, true)
	}

	private fun push(n: Node) {
		savePosition()
		grid.clearSelection()
		if (bar.searching) stopSearch(false)
		while (path.size > index + 1) path.removeAt(path.size - 1)
		path.add(n)
		index++
		updateBar()
		refresh(false, true)
	}

	protected fun resetPath() {
		savePosition()
		path.clear(); path.add(Node(null, getString(rootName))); index = 0
		grid.clearSelection()
		updateBar()
		refresh(false, true)
	}

	private fun startSearch() {
		savePosition()
		shownKey = null
		bar.startSearch()
	}

	private fun stopSearch(reload: Boolean = true) {
		query = ""
		bar.stopSearch(leftMode())
		updateBar()
		if (reload) refresh(false, true)
	}

	// data //

	private fun hasPerm(): Boolean =
		Build.VERSION.SDK_INT < 23 || checkSelfPermission(readPerm) == PackageManager.PERMISSION_GRANTED

	private fun askPerm() {
		if (Build.VERSION.SDK_INT >= 23) requestPermissions(allPerms, 1)
	}

	override fun onRequestPermissionsResult(rc: Int, perms: Array<out String>, res: IntArray) {
		App.dirty = true
		refresh(true)
	}

	override fun onEmptyClick() {
		if (hasPerm()) return
		if (Build.VERSION.SDK_INT >= 23 && !shouldShowRequestPermissionRationale(readPerm) && askedPerm) {
			startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
		} else askPerm()
	}

	protected fun refresh(reload: Boolean, resetScroll: Boolean = false) {
		val my = ++gen
		val node = path[index]
		val o = options(node)
		val key = if (o.query.isBlank()) "${o.mode}|${node.dir ?: ""}" else null
		val app = applicationContext
		val perm = hasPerm()
		Thread {
			if (reload || Index.items.isEmpty()) {
				Index.load(app)
				App.dirty = false
			}
			val b = Browse.build(source(Index.items), node, o)
			ui.post { if (my == gen && !isDestroyed) show(b, o.pins, perm, resetScroll, key) }
		}.start()
	}

	private fun show(b: Built, pins: Set<String>, perm: Boolean, resetScroll: Boolean, key: String?) {
		built = b
		grid.pins = pins
		grid.emptyText = when {
			!perm -> getString(grantMessage)
			b.cells.isEmpty() -> getString(emptyMessage)
			else -> ""
		}
		grid.cells = b.cells
		// keep scroll
		if (key == null) { if (resetScroll) grid.scrollToStart() }
		else if (resetScroll || key != shownKey) grid.restore(positions[key])
		shownKey = key
		grid.endRefresh()
		onShown(perm)
	}

	override fun onRefresh() {
		grid.startRefresh()
		Thumbs.clear()
		App.dirty = true
		refresh(true)
	}

	// grid callbacks //

	override fun onCellClick(cell: Cell, index: Int) {
		if (cell.type == T_DIR) { push(Node(cell.dir, cell.label)); return }
		val m = cell.item ?: return
		openItem(m, built?.pics ?: return)
	}

	override fun onSelectionChanged() {
		val n = grid.selected.size
		selMenu.update(n, getString(R.string.cd_selection, n))
	}

	override fun onColsChanged(pictures: Boolean, n: Int) {
		sp.edit().putInt(if (pictures) Prefs.COLS_PIC else Prefs.COLS_DIR, n).apply()
	}

	// menu //

	private fun showMenu() {
		val pm = PopupMenu(this, bar.more)
		val folder = path[index].dir != null
		pm.menu.add(0, if (folder) R.string.search_in_folder else R.string.search, 0, if (folder) R.string.search_in_folder else R.string.search)
		pm.menu.add(0, R.string.refresh, 0, R.string.refresh)
		pm.menu.add(0, R.string.group_by, 0, R.string.group_by)
		pm.menu.add(0, R.string.columns, 0, R.string.columns)
		pm.menu.add(0, R.string.show_hidden, 0, R.string.show_hidden).apply { isCheckable = true; isChecked = showHidden }
		addMenuItems(pm.menu, folder)
		pm.menu.add(0, R.string.settings, 0, R.string.settings)
		if (!folder) {
			pm.menu.add(0, R.string.help, 0, R.string.help)
			pm.menu.add(0, R.string.about, 0, R.string.about)
		}
		pm.setOnMenuItemClickListener { m ->
			when (m.itemId) {
				R.string.search, R.string.search_in_folder -> startSearch()
				R.string.refresh -> onRefresh()
				R.string.group_by -> pickGroup(folder)
				R.string.columns -> Dialogs.columns(this, grid.colsP, grid.colsD, columnsTitle) { p, f ->
					sp.edit().putInt(Prefs.COLS_PIC, p).putInt(Prefs.COLS_DIR, f).apply()
					grid.colsP = p
					grid.colsD = f
				}
				R.string.show_hidden -> {
					showHidden = !showHidden
					if (showHidden && Saf.trees(this).isEmpty()) { retry = null; askFolder(path[index].dir) } else refresh(false)
				}
				R.string.settings -> startActivity(Intent(this, settingsScreen))
				R.string.help -> AlertDialog.Builder(this).setTitle(R.string.help).setMessage(helpMessage)
					.setPositiveButton(android.R.string.ok, null).show()
				R.string.about -> AboutDialog.show(this, aboutMessage, aboutLicense, SOURCE_URL, DONATE_URL)
				else -> onMenuItem(m.itemId)
			}
			true
		}
		pm.show()
	}

	// selection actions //

	protected fun selectedItems(): List<Item> {
		val out = LinkedHashSet<Item>()
		// a selected folder only stands for what the grid shows
		val all = source(Index.items).filter { selectable(it) }
		for (c in grid.selectedCells()) {
			if (c.type == T_PIC) c.item?.let { out.add(it) }
			else for (m in all) {
				if (m.dir == c.dir || (c.rec && m.dir.startsWith(c.dir + "/"))) out.add(m)
			}
		}
		return out.toList()
	}

	protected fun afterOp() {
		grid.clearSelection()
		App.dirty = true
		refresh(true)
	}

	private fun copyMove(move: Boolean) {
		val items = selectedItems()
		if (items.isEmpty()) return
		retry = null
		pickDestination(move) { dest ->
			ops.transfer(items, dest, move) { afterOp() }
		}
	}

	private fun deleteSel() {
		val items = selectedItems()
		if (items.isEmpty()) return
		val delete = { ops.delete(items) { afterOp() } }

		// Android 11+ asks by itself, but not for hidden files (SAF deletes them right away)
		if (Build.VERSION.SDK_INT >= 30 && items.none { it.doc != null }) { delete(); return }
		AlertDialog.Builder(this)
			.setMessage(getString(R.string.confirm_delete, items.size))
			.setPositiveButton(R.string.delete) { _, _ -> delete() }
			.setNegativeButton(android.R.string.cancel, null).show()
	}

	protected fun askFolder(dir: String?) {
		Toast.makeText(this, R.string.grant_hidden_folder, Toast.LENGTH_LONG).show()
		Saf.request(this, dir)
	}

	@Deprecated("Platform API")
	override fun onActivityResult(req: Int, res: Int, data: Intent?) {
		@Suppress("DEPRECATION") super.onActivityResult(req, res, data)
		if (ops.onResult(req, res)) return
		if (req == Saf.RC_TREE) {
			if (res == RESULT_OK && Saf.accept(this, data)) {
				retry?.invoke() ?: refresh(true)
			} else retry = null
			return
		}
	}
}
