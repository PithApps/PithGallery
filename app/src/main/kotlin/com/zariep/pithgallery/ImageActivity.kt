package com.zariep.pithgallery

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import android.webkit.MimeTypeMap
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.Toast
import com.zariep.pithlib.theme.Palette
import com.zariep.pithlib.theme.PithTheme
import com.zariep.pithlib.theme.icon

class ImageActivity : Activity(), ViewerView.Host {

	companion object {
		const val EXTRA_INDEX = "index"
		private const val STATE_PATH = "path"
	}

	private lateinit var viewer: ViewerView
	private lateinit var row: LinearLayout
	private lateinit var pin: ImageView
	private lateinit var more: ImageView
	private lateinit var ops: Ops
	private lateinit var pal: Palette
	private val items = ArrayList<Item>()
	private lateinit var editButton: ImageView
	private var external: Uri? = null // set when opened by another app
	private var savedPath: String? = null

	private val cur: Item? get() = items.getOrNull(viewer.index)

	override fun onCreate(state: Bundle?) {
		val sp = Prefs.sp(this)
		val theming = PithTheme(sp)
		setTheme(if (theming.isNight(this)) android.R.style.Theme_DeviceDefault_NoActionBar else android.R.style.Theme_DeviceDefault_Light_NoActionBar)
		super.onCreate(state)
		pal = theming.resolve(this)
		external = if (intent.action == Intent.ACTION_VIEW) intent.data else null
		savedPath = state?.getString(STATE_PATH)
		if (external == null) {
			items.addAll(Session.items)
			if (items.isEmpty()) { finish(); return }
		}
		ops = Ops(this)
		val d = resources.displayMetrics.density
		GalleryIcons.ensure()

		val root = FrameLayout(this)
		root.setBackgroundColor(pal.bg)
		viewer = ViewerView(this)
		viewer.host = this
		root.addView(viewer, FrameLayout.LayoutParams(-1, -1))

		row = LinearLayout(this)
		row.orientation = LinearLayout.HORIZONTAL
		row.gravity = Gravity.CENTER
		row.background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0x00000000, 0x88000000.toInt()))
		pin = barButton(this, "pin", R.string.pin) { togglePin() }
		editButton = barButton(this, "edit", R.string.edit) { edit() }
		more = barButton(this, "more", R.string.cd_more) { showMenu() }
		for (v in listOf(pin, editButton, more)) {
			row.addView(v, LinearLayout.LayoutParams(0, (56 * d).toInt(), 1f))
		}
		root.addView(row, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
		setContentView(root)

		root.setOnApplyWindowInsetsListener { _, ins ->
			val b = if (Build.VERSION.SDK_INT >= 30) ins.getInsets(WindowInsets.Type.systemBars()).bottom
			else @Suppress("DEPRECATION") ins.systemWindowInsetBottom
			row.setPadding(0, 0, 0, b)
			ins
		}
		@Suppress("DEPRECATION")
		if (Build.VERSION.SDK_INT < 35) {
			window.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS)
			window.statusBarColor = Color.TRANSPARENT
			window.navigationBarColor = Color.TRANSPARENT
		}
		val uri = external
		if (uri == null) viewer.setItems(items, intent.getIntExtra(EXTRA_INDEX, 0))
		else loadExternal(uri)
	}

	override fun onSaveInstanceState(out: Bundle) {
		super.onSaveInstanceState(out)
		if (::viewer.isInitialized) out.putString(STATE_PATH, cur?.path ?: savedPath)
	}

	// external open //

	// A picture known to the gallery is shown along with its folder, anything else on its own
	private fun loadExternal(uri: Uri) {
		row.visibility = View.INVISIBLE
		val app = applicationContext
		Thread {
			Index.load(app)
			val found = findInIndex(uri)
			val list = if (found == null) listOf(singleItem(uri)) else {
				val unlisted = Prefs.sp(app).strSet(Prefs.UNLISTED_DIRS)
				Index.items.filter {
					it === found || (!it.video && it.dir == found.dir && (!it.hidden || found.hidden) &&
						!Unlisted.has(unlisted, it))
				}
			}
			runOnUiThread {
				if (isFinishing || isDestroyed) return@runOnUiThread
				items.clear()
				items.addAll(list)
				var start = list.indexOfFirst { it.path == savedPath }
				if (start < 0) start = list.indexOfFirst { it === found }
				row.visibility = View.VISIBLE
				viewer.setItems(items, start.coerceAtLeast(0))
			}
		}.start()
	}

	private fun findInIndex(uri: Uri): Item? {
		if (uri.scheme == "file") return Index.items.firstOrNull { !it.video && it.path == uri.path }
		try {
			when (uri.authority) {
				MediaStore.AUTHORITY -> {
					val id = uri.lastPathSegment?.toLongOrNull()
					return Index.items.firstOrNull { !it.video && it.id == id }
				}
				"com.android.providers.media.documents" -> {
					val id = DocumentsContract.getDocumentId(uri).substringAfter(':').toLongOrNull()
					return Index.items.firstOrNull { !it.video && it.id == id }
				}
				"com.android.externalstorage.documents" -> {
					val path = Saf.pathOf(DocumentsContract.getDocumentId(uri))
					return Index.items.firstOrNull { !it.video && it.path == path }
				}
			}
		} catch (_: Exception) { /* not resolvable */ }
		return null
	}

	private fun singleItem(uri: Uri): Item {
		var name: String? = null
		if (uri.scheme == "content") {
			try {
				contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
					if (c.moveToFirst()) name = c.getString(0)
				}
			} catch (_: Exception) { }
		}
		var n = (name ?: uri.lastPathSegment ?: "image").substringAfterLast('/')
		// the extension decides the mime type and GIF playback
		val type = intent.type ?: try { contentResolver.getType(uri) } catch (_: Exception) { null }
		val ext = MimeTypeMap.getSingleton().getExtensionFromMimeType(type)
		if (ext != null && !n.contains('.')) n = "$n.$ext"
		return Item(-1, "/$n", System.currentTimeMillis(), false, uri)
	}

	// Not part of the library: it cannot be pinned, renamed, moved or deleted
	private fun isForeign(item: Item) = external != null && item.id < 0 && item.doc == external

	// host //

	override fun onTap() { row.visibility = if (row.visibility == View.VISIBLE) View.GONE else View.VISIBLE }

	override fun onIndex(i: Int) {
		if (items.isEmpty()) return
		if (i !in items.indices) {
			viewer.setItems(items, i.coerceIn(0, items.size - 1))
			return
		}
		updatePin()
	}

	override fun onFailedTap(item: Item) {
		val v = Apps.viewIntent(item) ?: return Apps.unavailable(this)
		Apps.launch(this, Prefs.APP_FALLBACK, v)
	}

	private fun updatePin() {
		if (items.isEmpty()) return
		val item = cur ?: return
		val foreign = isForeign(item)
		pin.visibility = if (foreign) View.GONE else View.VISIBLE
		// a file:// address cannot be handed to another app
		editButton.visibility = if (foreign && item.doc?.scheme == "file") View.GONE else View.VISIBLE
		val on = item.path in Prefs.sp(this).strSet(Prefs.PINS)
		pin.icon("pin", if (on) pal.accent else Color.WHITE)
	}

	override fun onDismiss() {
		finish()
		@Suppress("DEPRECATION") overridePendingTransition(0, android.R.anim.fade_out)
	}

	// actions //

	private fun togglePin() {
		val item = cur ?: return
		val sp = Prefs.sp(this)
		val s = sp.strSet(Prefs.PINS)
		if (!s.remove(item.path)) s.add(item.path)
		sp.putSet(Prefs.PINS, s)
		updatePin()
	}

	private fun edit() {
		val item = cur ?: return
		val i = Apps.editIntent(item) ?: return Apps.unavailable(this)
		// we only hold read access to a picture from another app
		if (isForeign(item)) i.flags = Intent.FLAG_GRANT_READ_URI_PERMISSION
		Apps.launch(this, Prefs.APP_EDITOR, i)
	}

	private fun remove(item: Item) {
		val i = items.indexOf(item)
		if (i < 0) return
		val at = viewer.index
		items.removeAt(i)
		if (items.isEmpty()) { finish(); return }
		viewer.setItems(items, if (i < at) at - 1 else minOf(at, items.size - 1))
	}

	private fun showMenu() {
		val pm = PopupMenu(this, more)
		val item = cur ?: return
		val entries = when {
			!isForeign(item) -> listOf(R.string.properties, R.string.rename, R.string.delete, R.string.copy_clipboard,
				R.string.copy_to, R.string.move_to, R.string.open_with, R.string.set_as, R.string.settings)
			item.doc?.scheme == "file" -> listOf(R.string.properties, R.string.copy_to, R.string.settings)
			else -> listOf(R.string.properties, R.string.copy_clipboard, R.string.copy_to, R.string.open_with,
				R.string.set_as, R.string.settings)
		}
		for (r in entries) {
			pm.menu.add(0, r, 0, r)
		}
		pm.setOnMenuItemClickListener { m ->
			val it = cur ?: return@setOnMenuItemClickListener true
			when (m.itemId) {
				R.string.properties -> Dialogs.properties(this, it)
				R.string.rename -> Dialogs.input(this, R.string.rename, it.name) { n ->
					ops.rename(it, n) { ok ->
						Toast.makeText(this, if (ok) R.string.renamed else R.string.failed, Toast.LENGTH_SHORT).show()
						updatePin(); viewer.invalidate()
					}
				}
				R.string.delete -> confirmDeleteOne(this, ops, it) { if (!isFinishing) remove(it) }
				R.string.copy_clipboard -> {
					val u = it.uri
					if (u == null) Apps.unavailable(this) else {
						(getSystemService(CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newUri(contentResolver, it.name, u))
						Toast.makeText(this, R.string.copied, Toast.LENGTH_SHORT).show()
					}
				}
				R.string.copy_to -> GalleryDialogs.pickFolder(this, false) { d -> ops.transfer(listOf(it), d, false) { } }
				R.string.move_to -> GalleryDialogs.pickFolder(this, true) { d ->
					ops.transfer(listOf(it), d, true) {
						if (!isFinishing) remove(it)
					}
				}
				R.string.open_with -> Apps.openWith(this, it)
				R.string.set_as -> Apps.setAs(this, it)
				R.string.settings -> startActivity(Intent(this, SettingsActivity::class.java))
			}
			true
		}
		pm.show()
	}

	@Deprecated("Platform API")
	override fun onActivityResult(req: Int, res: Int, data: Intent?) {
		@Suppress("DEPRECATION") super.onActivityResult(req, res, data)
		if (ops.onResult(req, res)) return
		if (req == Saf.RC_TREE && res == RESULT_OK) Saf.accept(this, data) // asked by the folder picker
	}
}
