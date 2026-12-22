package com.zariep.pithgallery

import android.app.Activity
import android.media.MediaScannerConnection
import android.os.Handler
import android.os.Looper
import android.provider.DocumentsContract
import android.widget.Toast
import java.io.File

class HideOps(private val a: Activity, private val need: (String) -> Unit) {
	private val cr get() = a.contentResolver

	private fun toast(r: Int) = Toast.makeText(a, r, Toast.LENGTH_LONG).show()

	// Android ignores .nomedia and they cannot be renamed
	private fun protectedDir(d: String): Boolean {
		val prim = Index.primary
		val p = d.split('/')
		return d == prim || (p.size == 3 && p[1] == "storage") ||
			d in listOf("$prim/DCIM", "$prim/Pictures", "$prim/Download")
	}

	// [files] and [dirs] = user selection
	fun apply(files: List<Item>, dirs: List<String>, hide: Boolean, done: () -> Unit) {
		val okDirs = dirs.filter { !protectedDir(it) }
		if (okDirs.size < dirs.size) toast(R.string.cant_hide)

		// all grants must be there before anything changes
		for (path in files.map { it.dir } + okDirs) {
			if (Saf.docUri(a, path) == null) { need(path); return }
		}

		val touched = LinkedHashSet<String>()
		var failed = false
		for (m in files) {
			val old = m.path
			val name = if (hide) "." + m.name.trimStart('.') else m.name.trimStart('.')
			if (name == m.name) {
				if (!hide && m.hidden) toast(R.string.unhide_folder_instead)
				continue
			}
			val new = rename(old, name)
			if (new == null) { failed = true; continue }
			movePin(old, new)
			touched.add(old); touched.add(new)
		}
		for (d in okDirs) {
			val inside = Index.items.filter { it.dir == d || it.dir.startsWith("$d/") }.map { it.path }
			try {
				if (hide) {
					if (!File(d, ".nomedia").exists())
						DocumentsContract.createDocument(cr, Saf.docUri(a, d)!!, "application/octet-stream", ".nomedia")
					touched.add(d)
					touched.addAll(inside)
				} else {
					val marker = Saf.docUri(a, "$d/.nomedia")!!
					try { DocumentsContract.deleteDocument(cr, marker) } catch (_: Exception) { /* there was none */ }
					var now = d
					val name = d.substringAfterLast('/')
					if (name.startsWith(".")) now = rename(d, name.trimStart('.')) ?: d.also { failed = true }
					touched.add(now)
					touched.addAll(inside.map { now + it.removePrefix(d) })
				}
			} catch (_: Exception) { failed = true }
		}
		if (failed) toast(R.string.failed)
		rescan(touched.toList(), done)
	}

	private fun rename(path: String, name: String): String? = try {
		val uri = Saf.docUri(a, path)
		if (uri == null) null else DocumentsContract.renameDocument(cr, uri, name)
			?.let { Saf.pathOf(DocumentsContract.getDocumentId(it)) }
	} catch (_: Exception) { null }

	private fun movePin(old: String, new: String) {
		val sp = Prefs.sp(a)
		val pins = sp.strSet(Prefs.PINS)
		if (pins.remove(old)) { pins.add(new); sp.putSet(Prefs.PINS, pins) }
	}

	// Lets MediaStore catch up before the grid reloads
	private fun rescan(paths: List<String>, done: () -> Unit) {
		val ui = Handler(Looper.getMainLooper())
		if (paths.isEmpty()) { done(); return }
		var left = paths.size
		MediaScannerConnection.scanFile(a.applicationContext, paths.toTypedArray(), null) { _, _ ->
			ui.post { if (--left == 0) { App.dirty = true; done() } }
		}
	}
}
