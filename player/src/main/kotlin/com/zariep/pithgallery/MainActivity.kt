package com.zariep.pithgallery

import android.Manifest
import android.content.Intent
import android.os.Build
import android.os.Bundle

class MainActivity : BrowserActivity() {

	private val group get() = sp.getString(PlayerPrefs.GROUP, PlayerPrefs.GROUP_FOLDER) ?: PlayerPrefs.GROUP_FOLDER

	override val rootName = R.string.root_name
	override val emptyMessage = R.string.empty
	override val grantMessage = R.string.grant_hint
	override val helpMessage = R.string.help_message
	override val aboutMessage = R.string.about_message
	override val aboutLicense = R.string.about_license
	override val columnsTitle = R.string.cols_videos
	override val settingsScreen = PlayerSettingsActivity::class.java
	override val readPerm: String
		get() = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_VIDEO else Manifest.permission.READ_EXTERNAL_STORAGE
	override val allPerms: Array<String>
		get() = if (Build.VERSION.SDK_INT in 23..28)
			arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE, Manifest.permission.WRITE_EXTERNAL_STORAGE)
		else arrayOf(readPerm)

	override fun startMode() = if (group == PlayerPrefs.GROUP_FOLDER) Prefs.MODE_FOLDERS else Prefs.MODE_ALL

	override fun onCreate(state: Bundle?) {
		super.onCreate(state)
		mode = startMode()
	}

	override fun onResume() {
		super.onResume()
		if (mode != startMode()) { mode = startMode(); resetPath() } // changed in settings
	}

	override fun options(node: Node) = Opts(mode,
		if (node.dir == null) group == PlayerPrefs.GROUP_DATE else sp.getBoolean(Prefs.AS_DATES, false),
		showHidden, true, emptySet(), emptySet(), query, "")

	override fun source(all: List<Item>) = all.filter { it.video }

	override fun openItem(m: Item, shown: List<Item>) {
		Session.items = shown
		startActivity(Intent(this, PlayerActivity::class.java)
			.putExtra(PlayerActivity.EXTRA_INDEX, shown.indexOf(m).coerceAtLeast(0)))
	}

	override fun pickDestination(move: Boolean, onPick: (String) -> Unit) = PlayerDialogs.pickVideoFolder(this, move, onPick)

	override fun pickGroup(folder: Boolean) {
		if (folder) Dialogs.groupBy(this, sp.getBoolean(Prefs.AS_DATES, false)) {
			sp.edit().putBoolean(Prefs.AS_DATES, it).apply()
			refresh(false)
		} else PlayerDialogs.playerGroup(this, group) {
			sp.edit().putString(PlayerPrefs.GROUP, it).apply()
			mode = startMode()
			resetPath()
		}
	}
}
