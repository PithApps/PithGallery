package com.zariep.pithgallery

import android.content.Context
import android.content.SharedPreferences

object Prefs {
	const val VIEW_MODE = "view_mode" // folders / all / subfolders
	const val AS_DATES = "as_dates"
	const val SCROLL = "scroll_mode" // vertical / horizontal
	const val SHOW_HIDDEN = "show_hidden_default"
	const val UNLISTED_DIRS = "unlisted_dirs" // files and folders, see Unlisted
	const val PINS = "pins"
	const val CLEANUP = "cleanup"
	const val COLS_PIC = "cols_pic"
	const val COLS_DIR = "cols_dir"
	const val TRASH = "use_trash"
	const val DELETE_EMPTY = "delete_empty"
	const val CAMERA_ICON = "camera_icon"
	const val ANIM_GIF = "anim_gif"
	const val APP_EDITOR = "app_editor"
	const val APP_VIDEO = "app_video"
	const val APP_FALLBACK = "app_fallback"

	const val MODE_FOLDERS = "folders"
	const val MODE_ALL = "all"
	const val MODE_SUB = "subfolders"

	fun sp(c: Context): SharedPreferences =
		c.getSharedPreferences(c.packageName.substringAfterLast('.'), Context.MODE_PRIVATE)
}

fun SharedPreferences.strSet(key: String): MutableSet<String> = HashSet(getStringSet(key, null) ?: emptySet())
fun SharedPreferences.putSet(key: String, s: Set<String>) = edit().putStringSet(key, s).apply()

object App {
	@Volatile var dirty = true // media index must be reloaded
}
