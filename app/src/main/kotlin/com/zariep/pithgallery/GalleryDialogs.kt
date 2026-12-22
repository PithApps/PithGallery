package com.zariep.pithgallery

import android.app.Activity
import android.app.AlertDialog
import android.text.InputType
import android.widget.CheckBox
import android.widget.EditText
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.TextView
import android.widget.Toast

object GalleryDialogs {

	// Pick the destination of a move or copy in a folder grid, or make a new folder
	fun pickFolder(a: Activity, move: Boolean, onPick: (String) -> Unit) {
		FolderGrid(a, false).pick(if (move) R.string.move_to else R.string.copy_to,
			if (move) R.string.move_here else R.string.copy_here, onPick)
	}

	fun displayMode(a: Activity, mode: String, dates: Boolean, onOk: (String, Boolean) -> Unit) {
		val modes = listOf(Prefs.MODE_FOLDERS to R.string.mode_folders, Prefs.MODE_ALL to R.string.mode_all, Prefs.MODE_SUB to R.string.mode_sub)
		val l = Dialogs.column(a)
		val g = RadioGroup(a)
		val ids = ArrayList<Int>()
		for ((k, res) in modes) {
			val rb = RadioButton(a)
			rb.id = android.view.View.generateViewId()
			rb.setText(res)
			rb.isChecked = k == mode
			g.addView(rb)
			ids.add(rb.id)
		}
		l.addView(g)
		val cb = CheckBox(a)
		cb.setText(R.string.as_dates)
		cb.isChecked = dates
		l.addView(cb)
		AlertDialog.Builder(a).setTitle(R.string.display_mode).setView(l)
			.setPositiveButton(android.R.string.ok) { _, _ ->
				val i = ids.indexOf(g.checkedRadioButtonId)
				onOk(if (i >= 0) modes[i].first else mode, cb.isChecked)
			}
			.setNegativeButton(android.R.string.cancel, null).show()
	}

	/// Auto cleanup
	fun cleanup(a: Activity, dirs: List<String>) {
		val sp = Prefs.sp(a)
		val cfg = Cleanup.read(sp)
		val first = cfg[dirs[0]]
		val l = Dialogs.column(a)
		val t = TextView(a)
		t.text = a.getString(R.string.cleanup_older)
		l.addView(t)
		val days = EditText(a)
		days.inputType = InputType.TYPE_CLASS_NUMBER
		days.setHint(R.string.cleanup_days)
		if (first != null) days.setText(first.days.toString())
		l.addView(days)
		val ask = CheckBox(a)
		ask.setText(R.string.cleanup_ask)
		ask.isChecked = first?.ask ?: true
		l.addView(ask)
		val names = dirs.joinToString(", ") { it.substringAfterLast('/') }
		AlertDialog.Builder(a).setTitle(a.getString(R.string.cleanup_title, names)).setView(l)
			.setPositiveButton(android.R.string.ok) { _, _ ->
				val n = days.text.toString().toIntOrNull()
				if (n == null || n < 1) { Toast.makeText(a, R.string.cleanup_invalid, Toast.LENGTH_SHORT).show(); return@setPositiveButton }
				for (d in dirs) {
					cfg[d] = Cleanup.Rule(n, ask.isChecked)
				}
				Cleanup.write(sp, cfg)
			}
			.setNeutralButton(R.string.cleanup_off) { _, _ ->
				for (d in dirs) { cfg.remove(d) }
				Cleanup.write(sp, cfg)
			}
			.setNegativeButton(android.R.string.cancel, null).show()
	}

	// unlisted Folder grid
	fun manageUnlisted(a: Activity) = FolderGrid(a, true).manageUnlisted()
}
