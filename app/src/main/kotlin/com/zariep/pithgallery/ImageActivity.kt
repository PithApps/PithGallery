package com.zariep.pithgallery

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.Toast
import com.zariep.pithlib.theme.Palette
import com.zariep.pithlib.theme.PithTheme
import com.zariep.pithlib.theme.icon

class ImageActivity : Activity(), ViewerView.Host {

	companion object { const val EXTRA_INDEX = "index" }

	private lateinit var viewer: ViewerView
	private lateinit var row: LinearLayout
	private lateinit var pin: ImageView
	private lateinit var more: ImageView
	private lateinit var ops: Ops
	private lateinit var pal: Palette
	private val items = ArrayList<Item>()

	private val cur: Item? get() = items.getOrNull(viewer.index)

	override fun onCreate(state: Bundle?) {
		val sp = Prefs.sp(this)
		val theming = PithTheme(sp)
		setTheme(if (theming.isNight(this)) android.R.style.Theme_DeviceDefault_NoActionBar else android.R.style.Theme_DeviceDefault_Light_NoActionBar)
		super.onCreate(state)
		pal = theming.resolve(this)
		items.addAll(Session.items)
		if (items.isEmpty()) { finish(); return }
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
		val edit = barButton(this, "edit", R.string.edit) { edit() }
		more = barButton(this, "more", R.string.cd_more) { showMenu() }
		for (v in listOf(pin, edit, more)) {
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
		viewer.setItems(items, intent.getIntExtra(EXTRA_INDEX, 0))
	}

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
		for (r in listOf(R.string.properties, R.string.rename, R.string.delete, R.string.copy_clipboard, R.string.copy_to,
			R.string.move_to, R.string.open_with, R.string.set_as, R.string.settings)) {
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
