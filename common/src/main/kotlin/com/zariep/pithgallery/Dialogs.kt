package com.zariep.pithgallery

import android.app.Activity
import android.app.AlertDialog
import android.graphics.BitmapFactory
import android.text.InputType
import android.text.format.Formatter
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.NumberPicker
import android.widget.TextView
import android.widget.Toast
import java.io.File
import java.text.DateFormat
import java.util.Date

object Dialogs {

	fun pad(a: Activity) = (20 * a.resources.displayMetrics.density).toInt()

	fun column(a: Activity): LinearLayout {
		val l = LinearLayout(a)
		l.orientation = LinearLayout.VERTICAL
		l.setPadding(pad(a), pad(a) / 2, pad(a), 0)
		return l
	}

	fun properties(a: Activity, m: Item, extra: String? = null) {
		val sb = StringBuilder()
		sb.append(a.getString(R.string.p_name)).append(": ").append(m.name).append('\n')
		sb.append(a.getString(R.string.p_path)).append(": ").append(m.dir).append('\n')
		sb.append(a.getString(R.string.p_size)).append(": ").append(Formatter.formatFileSize(a, m.size(a))).append('\n')
		sb.append(a.getString(R.string.p_date)).append(": ").append(DateFormat.getDateTimeInstance().format(Date(m.date))).append('\n')
		sb.append(a.getString(R.string.p_type)).append(": ").append(m.mime)
		if (!m.video) {
			val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
			try { m.open(a).use { BitmapFactory.decodeStream(it, null, o) } } catch (_: Exception) { }
			if (o.outWidth > 0) {
				sb.append('\n').append(a.getString(R.string.p_dims)).append(": ").append(o.outWidth).append(" × ").append(o.outHeight)
				sb.append(" (").append("%.1f".format(o.outWidth.toLong() * o.outHeight / 1_000_000.0)).append(" MP)")
			}
		}
		if (extra != null) sb.append('\n').append(extra)
		AlertDialog.Builder(a).setTitle(R.string.properties).setMessage(sb).setPositiveButton(android.R.string.ok, null).show()
	}

	fun input(a: Activity, title: Int, initial: String, onOk: (String) -> Unit) {
		val e = EditText(a)
		e.setText(initial)
		e.setSingleLine()
		e.setSelection(0, initial.substringBeforeLast('.').length)
		val l = column(a)
		l.addView(e)
		AlertDialog.Builder(a).setTitle(title).setView(l)
			.setPositiveButton(android.R.string.ok) { _, _ ->
				val s = e.text.toString().trim()
				if (s.isNotEmpty() && !s.contains('/')) onOk(s)
			}
			.setNegativeButton(android.R.string.cancel, null).show()
	}

	fun groupBy(a: Activity, dates: Boolean, onPick: (Boolean) -> Unit) {
		AlertDialog.Builder(a).setTitle(R.string.group_by)
			.setSingleChoiceItems(arrayOf(a.getString(R.string.group_none), a.getString(R.string.group_date)), if (dates) 1 else 0) { d, i ->
				onPick(i == 1)
				d.dismiss()
			}.show()
	}

	fun columns(a: Activity, pics: Int, dirs: Int, picsTitle: Int, onOk: (Int, Int) -> Unit) {
		fun picker(title: Int, v: Int, max: Int, l: LinearLayout): NumberPicker {
			val t = TextView(a)
			t.setText(title)
			l.addView(t)
			val p = NumberPicker(a)
			p.minValue = 1
			p.maxValue = max
			p.value = v.coerceIn(1, max)
			p.wrapSelectorWheel = false
			l.addView(p)
			return p
		}
		val l = column(a)
		val pp = picker(picsTitle, pics, 12, l)
		val dp = picker(R.string.cols_folders, dirs, 5, l)
		AlertDialog.Builder(a).setTitle(R.string.columns).setView(l)
			.setPositiveButton(android.R.string.ok) { _, _ -> onOk(pp.value, dp.value) }
			.setNegativeButton(android.R.string.cancel, null).show()
	}

	fun hiddenAccess(a: Activity) {
		val trees = Saf.trees(a)
		val labels = trees.map { Saf.treePath(it).removePrefix(Index.primary + "/") }.toTypedArray()
		AlertDialog.Builder(a).setTitle(R.string.s_manage_hidden)
			.setItems(labels) { _, i ->
				AlertDialog.Builder(a).setTitle(labels[i]).setMessage(R.string.remove_access)
					.setPositiveButton(android.R.string.ok) { _, _ -> Saf.release(a, trees[i]) }
					.setNegativeButton(android.R.string.cancel, null).show()
			}
			.setPositiveButton(R.string.grant_folder) { _, _ -> Saf.request(a, null) }
			.setNegativeButton(android.R.string.cancel, null).show()
	}
}
