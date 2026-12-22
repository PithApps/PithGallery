package com.zariep.pithgallery

import android.app.Activity
import android.app.AlertDialog
import android.text.InputType
import android.widget.EditText
import android.widget.Toast

object PlayerDialogs {

	fun playerGroup(a: Activity, group: String, onPick: (String) -> Unit) {
		val keys = listOf(PlayerPrefs.GROUP_FOLDER, PlayerPrefs.GROUP_DATE, PlayerPrefs.GROUP_NONE)
		val labels = arrayOf(a.getString(R.string.group_folder), a.getString(R.string.group_date), a.getString(R.string.group_none))
		AlertDialog.Builder(a).setTitle(R.string.group_by)
			.setSingleChoiceItems(labels, keys.indexOf(group)) { d, i ->
				onPick(keys[i])
				d.dismiss()
			}.show()
	}

	// Move / copy destination as a plain list, no thumbnails
	fun pickVideoFolder(a: Activity, move: Boolean, onPick: (String) -> Unit) {
		val movies = Index.primary + "/Movies"
		val dirs = (Index.items.filter { it.video && !it.hidden }.map { it.dir } + movies)
			.distinct().sortedBy { it.lowercase() }
		val labels = dirs.map { it.removePrefix(Index.primary + "/") }.toTypedArray()
		AlertDialog.Builder(a).setTitle(if (move) R.string.move_to else R.string.copy_to)
			.setItems(labels) { _, i -> onPick(dirs[i]) }
			.setNeutralButton(R.string.new_folder) { _, _ ->
				Dialogs.input(a, R.string.new_video_folder_title, "") { onPick("$movies/$it") }
			}
			.setNegativeButton(android.R.string.cancel, null).show()
	}

	fun doubleTapSeconds(a: Activity, onDone: () -> Unit) {
		val sp = Prefs.sp(a)
		val e = EditText(a)
		e.inputType = InputType.TYPE_CLASS_NUMBER
		e.setText(sp.getInt(PlayerPrefs.SKIP, PlayerPrefs.DEFAULT_SKIP).toString())
		e.selectAll()
		val l = Dialogs.column(a)
		l.addView(e)
		AlertDialog.Builder(a).setTitle(R.string.s_skip).setView(l)
			.setPositiveButton(android.R.string.ok) { _, _ ->
				val n = e.text.toString().toIntOrNull()
				if (n == null || n !in 1..3600) Toast.makeText(a, R.string.skip_invalid, Toast.LENGTH_SHORT).show()
				else { sp.edit().putInt(PlayerPrefs.SKIP, n).apply(); onDone() }
			}
			.setNegativeButton(android.R.string.cancel, null).show()
	}

	fun goToTime(a: Activity, current: Int, duration: Int, onOk: (Int) -> Unit) {
		val e = EditText(a)
		e.inputType = InputType.TYPE_CLASS_DATETIME or InputType.TYPE_DATETIME_VARIATION_TIME
		e.setSingleLine()
		e.setText(Times.format(current))
		e.hint = a.getString(R.string.go_to_time_hint)
		e.selectAll()
		val l = Dialogs.column(a)
		l.addView(e)
		val d = AlertDialog.Builder(a).setTitle(R.string.go_to_time).setMessage(a.getString(R.string.go_to_time_max, Times.format(duration)))
			.setView(l)
			.setPositiveButton(android.R.string.ok) { _, _ ->
				val ms = Times.parse(e.text.toString())
				if (ms == null) Toast.makeText(a, R.string.go_to_time_invalid, Toast.LENGTH_SHORT).show()
				else onOk(ms.coerceAtMost(duration))
			}
			.setNegativeButton(android.R.string.cancel, null).create()
		d.window?.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE)
		d.show()
		e.requestFocus()
	}
}
