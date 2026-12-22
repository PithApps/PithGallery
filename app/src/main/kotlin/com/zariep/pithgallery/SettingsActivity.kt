package com.zariep.pithgallery

import android.content.Intent
import com.zariep.pithlib.settings.*
import com.zariep.pithlib.theme.Slot
import com.zariep.pithlib.theme.AboutDialog

class SettingsActivity : com.zariep.pithlib.settings.SettingsActivity() {

	override val prefs get() = Prefs.sp(this)
	override val backupName = "pithgallery"
	override val info = AppInfo(help = R.string.help_message, desc = R.string.about_message, license = R.string.about_license, sourceUrl = SOURCE_URL, donateUrl = DONATE_URL)

	private fun forget(key: String) {
		prefs.edit().remove(key).apply()
		toast(getString(R.string.reset_done))
	}

	override val tree by lazy {
		SettingsTree(
			menu("root", R.string.n_root, 0,

				menu("appearance", R.string.n_appearance, R.string.n_appearance_sum,

					leaf("colors", R.string.n_colors, R.string.n_colors_sum,
						Choice("theme", R.string.s_theme, 0,
							listOf(R.string.theme_system, R.string.theme_light, R.string.theme_dark),
							listOf("system", "light", "dark"), "system"),
						Header(R.string.hdr_colors),
						ColorPref(Slot.BG.key, R.string.s_color_bg),
						ColorPref(Slot.BG2.key, R.string.s_color_bg2),
						ColorPref(Slot.FG.key, R.string.s_color_fg),
						ColorPref(Slot.ACCENT.key, R.string.s_color_accent),
						ColorPref(Slot.ON_ACCENT.key, R.string.s_color_accent_fg),
						Header(R.string.hdr_theme_transfer),
						Act("share_theme", R.string.s_share_theme, R.string.s_share_theme_sum) { shareTheme() },
						Act("paste_theme", R.string.s_paste_theme, R.string.s_paste_theme_sum) { pasteTheme() }
					),

					leaf("layout", R.string.n_layout, R.string.n_layout_sum,
						Choice(Prefs.SCROLL, R.string.s_scroll, 0,
							listOf(R.string.scroll_vertical, R.string.scroll_horizontal),
							listOf("vertical", "horizontal"), "vertical"),
						Choice(Prefs.VIEW_MODE, R.string.s_view_mode, R.string.s_view_mode_sum,
							listOf(R.string.mode_folders, R.string.mode_all, R.string.mode_sub),
							listOf(Prefs.MODE_FOLDERS, Prefs.MODE_ALL, Prefs.MODE_SUB), Prefs.MODE_FOLDERS)
					)
				),

				leaf("listing", R.string.n_listing, R.string.n_listing_sum,
					Sw(Prefs.SHOW_HIDDEN, R.string.s_show_hidden, R.string.s_show_hidden_sum, false),
					Act("manage_hidden", R.string.s_manage_hidden, R.string.s_manage_hidden_sum) { Dialogs.hiddenAccess(this) },
					Act("manage_unlisted", R.string.s_manage_unlisted, R.string.s_manage_unlisted_sum) { GalleryDialogs.manageUnlisted(this) }
				),

				leaf("tools", R.string.n_tools, R.string.n_tools_sum,
					Act("reset_editor", R.string.s_reset_editor, R.string.s_reset_sum) { forget(Prefs.APP_EDITOR) },
					Act("reset_video", R.string.s_reset_video, R.string.s_reset_sum) { forget(Prefs.APP_VIDEO) },
					Act("reset_fallback", R.string.s_reset_fallback, R.string.s_reset_sum) { forget(Prefs.APP_FALLBACK) }
				),

				leaf("misc", R.string.n_misc, R.string.n_misc_sum,
					Sw(Prefs.TRASH, R.string.s_trash, R.string.s_trash_sum, false),
					Sw(Prefs.DELETE_EMPTY, R.string.s_delete_empty, R.string.s_delete_empty_sum, false),
					Sw(Prefs.CAMERA_ICON, R.string.s_camera, R.string.s_camera_sum, false),
					Sw(Prefs.ANIM_GIF, R.string.s_gif, R.string.s_gif_sum, false)
				)
			)
		)
	}

	@Deprecated("Deprecated in Java")
	override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
		if (requestCode == Saf.RC_TREE) { if (resultCode == RESULT_OK) Saf.accept(this, data); return }
		@Suppress("DEPRECATION") super.onActivityResult(requestCode, resultCode, data)
	}
}
