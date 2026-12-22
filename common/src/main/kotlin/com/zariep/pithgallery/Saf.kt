package com.zariep.pithgallery

import android.content.Context
import android.widget.Toast
import com.zariep.pithlib.saf.SafAccess

object Saf : SafAccess() {
	const val RC_TREE = SafAccess.RC_TREE

	init {
		register("image", "jpg", "jpeg", "png", "gif", "webp", "bmp", "heic", "heif", "avif")
		register("video", "mp4", "mkv", "webm", "3gp", "mov", "m4v")
	}

	override fun onGrantsChanged() { App.dirty = true }

	override fun onProblem(c: Context, problem: Problem) {
		val msg = if (problem == Problem.NO_PICKER) R.string.no_app else R.string.no_folder_access
		Toast.makeText(c, msg, Toast.LENGTH_LONG).show()
	}

	fun scan(c: Context, known: Set<String>): List<Item> =
		find(c, known).map { Item(-1, it.path, it.date, it.type == "video", it.uri, it.hidden) }
}
