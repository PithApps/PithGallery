package com.zariep.pithgallery

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import com.zariep.pithlib.settings.*
import com.zariep.pithlib.theme.Slot

class PlayerSettingsActivity : com.zariep.pithlib.settings.SettingsActivity() {

	override val prefs get() = Prefs.sp(this)
	override val backupName = "pithmedia"

	override val info = AppInfo(help = R.string.help_message, desc = R.string.about_message, license = R.string.about_license, sourceUrl = SOURCE_URL, donateUrl = DONATE_URL)

	override fun onCreate(savedInstanceState: Bundle?) {
		// the switch shows what the system really has
		prefs.edit().putBoolean(PlayerPrefs.HIDE_LAUNCHER, LauncherIcon.hidden(this)).commit()
		super.onCreate(savedInstanceState)
	}

	// applied on leaving: disabling the icon can close the task it started
	override fun onStop() {
		super.onStop()
		LauncherIcon.apply(this, prefs.getBoolean(PlayerPrefs.HIDE_LAUNCHER, false))
	}

	private fun forget(key: String) {
		prefs.edit().remove(key).apply()
		toast(getString(R.string.reset_done))
	}

	@Deprecated("Deprecated in Java")
	override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
		if (requestCode == Saf.RC_TREE) { if (resultCode == RESULT_OK) Saf.accept(this, data); return }
		@Suppress("DEPRECATION") super.onActivityResult(requestCode, resultCode, data)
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
						Choice(PlayerPrefs.GROUP, R.string.s_default_group, 0,
							listOf(R.string.group_folder, R.string.group_date, R.string.group_none),
							listOf(PlayerPrefs.GROUP_FOLDER, PlayerPrefs.GROUP_DATE, PlayerPrefs.GROUP_NONE), PlayerPrefs.GROUP_FOLDER)
					)
				),

				leaf("listing", R.string.n_listing, R.string.n_listing_sum,
					Sw(Prefs.SHOW_HIDDEN, R.string.s_show_hidden, R.string.s_show_hidden_sum, false),
					Act("manage_hidden", R.string.s_manage_hidden, R.string.s_manage_hidden_sum) { Dialogs.hiddenAccess(this) }
				),

				leaf("playback", R.string.n_playback, R.string.n_playback_sum,
					Act("skip", R.string.s_skip, R.string.s_skip_sum) { PlayerDialogs.doubleTapSeconds(this) {} }
				),

				leaf("tools", R.string.n_tools, R.string.n_tools_sum,
					Act("reset_fallback", R.string.s_reset_video_fallback, R.string.s_reset_sum) { forget(PlayerPrefs.APP_FALLBACK) }
				),

				leaf("misc", R.string.n_misc, R.string.n_misc_sum,
					Sw(PlayerPrefs.HIDE_LAUNCHER, R.string.s_hide_launcher, R.string.s_hide_launcher_sum, false),
					Sw(Prefs.TRASH, R.string.s_trash, R.string.s_trash_sum, false),
					Sw(Prefs.DELETE_EMPTY, R.string.s_delete_empty, R.string.s_delete_empty_sum, false)
				)
			)
		)
	}
}

object LauncherIcon {
	private fun launcherComponent(context: Context) =
		ComponentName(context, "com.zariep.pithgallery.Launcher")

	private fun settingsComponent(context: Context) =
		ComponentName(context, "com.zariep.pithgallery.PlayerSettingsActivity")

	fun hidden(context: Context): Boolean {
		val state = context.packageManager.getComponentEnabledSetting(launcherComponent(context))
		return state == PackageManager.COMPONENT_ENABLED_STATE_DISABLED ||
			state == PackageManager.COMPONENT_ENABLED_STATE_DISABLED_USER
	}

	fun apply(context: Context, hide: Boolean, killProcess: Boolean = true) {
		val pm = context.packageManager
		val appContext = context.applicationContext

		val settingsState = pm.getComponentEnabledSetting(settingsComponent(appContext))
		if (settingsState == PackageManager.COMPONENT_ENABLED_STATE_DISABLED ||
			settingsState == PackageManager.COMPONENT_ENABLED_STATE_DISABLED_USER
		) {
			pm.setComponentEnabledSetting(
				settingsComponent(appContext),
				PackageManager.COMPONENT_ENABLED_STATE_DEFAULT,
				PackageManager.DONT_KILL_APP
			)
		}

		if (hide == hidden(appContext)) return

		val targetState = if (hide) {
			PackageManager.COMPONENT_ENABLED_STATE_DISABLED
		} else {
			PackageManager.COMPONENT_ENABLED_STATE_DEFAULT
		}

		val flags = if (killProcess) 0 else PackageManager.DONT_KILL_APP
		pm.setComponentEnabledSetting(launcherComponent(appContext), targetState, flags)
	}
}