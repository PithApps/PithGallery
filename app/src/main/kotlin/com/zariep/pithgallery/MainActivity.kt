package com.zariep.pithgallery

import android.Manifest
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.Menu
import android.widget.Toast
import com.zariep.pithlib.theme.FloatingSelMenu

class MainActivity : BrowserActivity() {

	private var cleanupPending = false
	private var zipItems: List<Item> = emptyList()
	private val hider by lazy { HideOps(this) { dir -> askFolder(dir) } }

	override val rootName = R.string.root_name
	override val emptyMessage = R.string.empty
	override val grantMessage = R.string.grant_hint
	override val helpMessage = R.string.help_message
	override val aboutMessage = R.string.about_message
	override val aboutLicense = R.string.about_license
	override val columnsTitle = R.string.cols_pictures
	override val settingsScreen = SettingsActivity::class.java
	override val readPerm: String
		get() = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_IMAGES else Manifest.permission.READ_EXTERNAL_STORAGE
	override val allPerms: Array<String>
		get() = when {
			Build.VERSION.SDK_INT >= 33 -> arrayOf(Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO)
			Build.VERSION.SDK_INT >= 29 -> arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
			else -> arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE, Manifest.permission.WRITE_EXTERNAL_STORAGE)
		}
	override val hasCamera get() = sp.getBoolean(Prefs.CAMERA_ICON, false)
	override val animGif get() = sp.getBoolean(Prefs.ANIM_GIF, false)

	override fun onCreate(state: Bundle?) {
		GalleryIcons.ensure()
		cleanupPending = state == null
		super.onCreate(state)
	}

	override fun options(node: Node) = Opts(mode, dates, showHidden, showUnlisted, sp.strSet(Prefs.UNLISTED_DIRS),
		sp.strSet(Prefs.PINS), query, getString(R.string.pinned))

	override fun selectable(m: Item): Boolean =
		super.selectable(m) && (showUnlisted || !Unlisted.has(sp.strSet(Prefs.UNLISTED_DIRS), m))

	override fun onShown(permitted: Boolean) {
		if (cleanupPending && permitted) {
			cleanupPending = false
			Cleanup.run(this, ops) { refresh(true) }
		}
	}

	override fun openItem(m: Item, shown: List<Item>) {
		if (m.video) {
			val v = Apps.viewIntent(m) ?: return Apps.unavailable(this)
			Apps.launch(this, Prefs.APP_VIDEO, v)
			return
		}
		val list = shown.filter { !it.video }
		Session.items = list
		startActivity(Intent(this, ImageActivity::class.java).putExtra(ImageActivity.EXTRA_INDEX, list.indexOf(m).coerceAtLeast(0)))
	}

	override fun pickDestination(move: Boolean, onPick: (String) -> Unit) = GalleryDialogs.pickFolder(this, move, onPick)

	override fun pickGroup(folder: Boolean) = Dialogs.groupBy(this, dates) {
		dates = it
		sp.edit().putBoolean(Prefs.AS_DATES, it).apply()
		refresh(false)
	}

	// menu //

	override fun addMenuItems(menu: Menu, folder: Boolean) {
		menu.add(0, R.string.show_unlisted, 0, R.string.show_unlisted).apply { isCheckable = true; isChecked = showUnlisted }
		if (!folder) menu.add(0, R.string.display_mode, 0, R.string.display_mode)
	}

	override fun onMenuItem(id: Int): Boolean {
		when (id) {
			R.string.show_unlisted -> { showUnlisted = !showUnlisted; refresh(false) }
			R.string.display_mode -> GalleryDialogs.displayMode(this, mode, dates) { md, dt ->
				dates = dt
				sp.edit().putBoolean(Prefs.AS_DATES, dt).apply()
				if (md != mode) { mode = md; resetPath() } else refresh(false)
			}
			else -> return false
		}
		return true
	}

	// selection actions //

	override fun addSelectionActions(menu: FloatingSelMenu) = with(menu) {
		item(R.string.zip) { zipSel() }
		item(R.string.cleanup) { cleanupSel() }
		separator()
		toggle(::anyUnlisted, R.string.unlist, ::unlistSel, R.string.relist, ::relistSel)
		toggle(::anyHidden, R.string.hide_all, { hideSel(true) }, R.string.unhide_all, { hideSel(false) })
	}

	private fun anyUnlisted(): Boolean {
		val set = sp.strSet(Prefs.UNLISTED_DIRS)
		return selectedItems().any { Unlisted.has(set, it) }
	}

	private fun anyHidden(): Boolean = selectedItems().any { it.hidden } ||
		grid.selectedCells().any { it.type == T_DIR && it.dir.substringAfterLast('/').startsWith(".") }

	private fun unlistSel() {
		val set = sp.strSet(Prefs.UNLISTED_DIRS)
		for (c in grid.selectedCells()) {
			if (c.type == T_DIR) set.add(if (c.rec) c.dir + "/" else c.dir)
			else c.item?.let { set.add(it.path) }
		}
		sp.putSet(Prefs.UNLISTED_DIRS, set)
		grid.clearSelection()
		refresh(false)
	}

	// Drops every entry that covers something selected
	private fun relistSel() {
		val set = sp.strSet(Prefs.UNLISTED_DIRS)
		val items = selectedItems()
		set.removeAll { e -> items.any { Unlisted.covers(e, it) } }
		sp.putSet(Prefs.UNLISTED_DIRS, set)
		grid.clearSelection()
		refresh(false)
	}

	private fun hideSel(hide: Boolean) {
		val cells = grid.selectedCells()
		val files = cells.filter { it.type == T_PIC }.mapNotNull { it.item }
		val dirs = cells.filter { it.type == T_DIR }.map { it.dir }
		retry = { hider.apply(files, dirs, hide) { if (!isDestroyed) afterOp() } }
		retry?.invoke()
	}

	private fun zipSel() {
		zipItems = selectedItems().filter { true }
		if (zipItems.isEmpty()) return
		val i = Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("application/zip")
			.putExtra(Intent.EXTRA_TITLE, "gallery_" + System.currentTimeMillis() + ".zip")
		startActivityForResult(i, Zip.RC_ZIP)
	}

	private fun cleanupSel() {
		val dirs = LinkedHashSet<String>()
		for (c in grid.selectedCells()) {
			dirs.add(if (c.type == T_DIR) c.dir else c.item!!.dir)
		}
		if (dirs.isNotEmpty()) GalleryDialogs.cleanup(this, dirs.toList())
	}

	@Deprecated("Platform API")
	override fun onActivityResult(req: Int, res: Int, data: Intent?) {
		super.onActivityResult(req, res, data)
		if (req == Zip.RC_ZIP && res == RESULT_OK) {
			val u = data?.data ?: return
			Zip.zip(this, zipItems, u) { ok ->
				Toast.makeText(this, if (ok) R.string.zip_done else R.string.failed, Toast.LENGTH_SHORT).show()
				grid.clearSelection()
			}
		}
	}
}
