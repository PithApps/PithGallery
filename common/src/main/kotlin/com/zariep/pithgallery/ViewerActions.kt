package com.zariep.pithgallery

import android.app.Activity
import android.app.AlertDialog
import android.graphics.Color
import android.os.Build
import android.util.TypedValue
import android.widget.ImageView
import com.zariep.pithlib.theme.icon

// Shared by the picture viewer and the video player

fun barButton(a: Activity, id: String, desc: Int, click: () -> Unit): ImageView {
	AppIcons.ensure()
	val v = ImageView(a)
	v.icon(id, Color.WHITE)
	v.scaleType = ImageView.ScaleType.CENTER
	v.contentDescription = a.getString(desc)
	val tv = TypedValue()
	a.theme.resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, tv, true)
	v.setBackgroundResource(tv.resourceId)
	v.setOnClickListener { click() }
	return v
}

fun confirmDeleteOne(a: Activity, ops: Ops, item: Item, done: () -> Unit) {
	val delete = { ops.delete(listOf(item), done = done) }
	// Android 11+ asks by itself, but not for hidden files (SAF work)
	if (Build.VERSION.SDK_INT >= 30 && item.doc == null) { delete(); return }
	AlertDialog.Builder(a)
		.setMessage(a.getString(R.string.confirm_delete, 1))
		.setPositiveButton(R.string.delete) { _, _ -> delete() }
		.setNegativeButton(android.R.string.cancel, null).show()
}
