package com.zariep.pithgallery

import android.app.Activity
import android.app.AlertDialog
import android.content.ComponentName
import android.content.Intent
import android.content.pm.ResolveInfo
import android.os.Build
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast

object Apps {

	fun launch(a: Activity, prefKey: String, intent: Intent) {
		val sp = Prefs.sp(a)
		val saved = sp.getString(prefKey, null)?.let { ComponentName.unflattenFromString(it) }
		if (saved != null) {
			try { a.startActivity(Intent(intent).setComponent(saved)); return }
			catch (_: Exception) { sp.edit().remove(prefKey).apply() }
		}
		val list = a.packageManager.queryIntentActivities(intent, 0).filter { it.activityInfo.packageName != a.packageName }
		when {
			list.isEmpty() -> Toast.makeText(a, R.string.no_app, Toast.LENGTH_SHORT).show()
			list.size == 1 -> run(a, sp, prefKey, intent, list[0])
			else -> choose(a, sp, prefKey, intent, list)
		}
	}

	private fun run(a: Activity, sp: android.content.SharedPreferences, key: String, intent: Intent, ri: ResolveInfo) {
		val cn = ComponentName(ri.activityInfo.packageName, ri.activityInfo.name)
		sp.edit().putString(key, cn.flattenToString()).apply()
		try { a.startActivity(Intent(intent).setComponent(cn)) }
		catch (_: Exception) { Toast.makeText(a, R.string.no_app, Toast.LENGTH_SHORT).show() }
	}

	private fun choose(a: Activity, sp: android.content.SharedPreferences, key: String, intent: Intent, list: List<ResolveInfo>) {
		val pm = a.packageManager
		val d = a.resources.displayMetrics.density
		val adapter = object : ArrayAdapter<ResolveInfo>(a, 0, list) {
			override fun getView(pos: Int, v: View?, p: ViewGroup): View {
				val row = LinearLayout(a)
				row.gravity = Gravity.CENTER_VERTICAL
				row.setPadding((20 * d).toInt(), (10 * d).toInt(), (20 * d).toInt(), (10 * d).toInt())
				val icon = ImageView(a)
				icon.setImageDrawable(getItem(pos)!!.loadIcon(pm))
				row.addView(icon, LinearLayout.LayoutParams((40 * d).toInt(), (40 * d).toInt()))
				val t = TextView(a)
				t.text = getItem(pos)!!.loadLabel(pm)
				t.textSize = 16f
				t.setPadding((16 * d).toInt(), 0, 0, 0)
				row.addView(t)
				return row
			}
		}
		AlertDialog.Builder(a)
			.setTitle(R.string.choose_app)
			.setAdapter(adapter) { _, i -> run(a, sp, key, intent, list[i]) }
			.setNegativeButton(android.R.string.cancel, null)
			.show()
	}

	fun viewIntent(m: Item): Intent? {
		val u = m.uri ?: return null
		return Intent(Intent.ACTION_VIEW).setDataAndType(u, m.mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
	}

	fun editIntent(m: Item): Intent? {
		val u = m.uri ?: return null
		return Intent(Intent.ACTION_EDIT).setDataAndType(u, m.mime)
			.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
	}

	fun openWith(a: Activity, m: Item) {
		val i = viewIntent(m) ?: return unavailable(a)
		val chooser = Intent.createChooser(i, a.getString(R.string.open_with))
		if (Build.VERSION.SDK_INT >= 24) chooser.putExtra(Intent.EXTRA_EXCLUDE_COMPONENTS,
			arrayOf(ComponentName(a, a.javaClass)))
		a.startActivity(chooser)
	}

	fun setAs(a: Activity, m: Item) {
		val u = m.uri ?: return unavailable(a)
		val i = Intent(Intent.ACTION_ATTACH_DATA).setDataAndType(u, m.mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
		a.startActivity(Intent.createChooser(i, a.getString(R.string.set_as)))
	}

	fun share(a: Activity, list: List<Item>) {
		val uris = ArrayList(list.mapNotNull { it.uri })
		if (uris.isEmpty()) return unavailable(a)
		val allImg = list.none { it.video }
		val i = if (uris.size == 1) Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uris[0])
		else Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
		i.type = if (uris.size == 1) list.first { it.uri != null }.mime else if (allImg) "image/*" else "*/*"
		i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
		a.startActivity(Intent.createChooser(i, a.getString(R.string.share)))
	}

	fun unavailable(a: Activity) = Toast.makeText(a, R.string.not_for_hidden, Toast.LENGTH_SHORT).show()
}
