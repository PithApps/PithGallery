package com.zariep.pithgallery

import android.app.Activity
import android.app.RecoverableSecurityException
import android.content.ContentValues
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.widget.Toast
import java.io.File

class Ops(private val a: Activity) {

	companion object {
		const val RC_WRITE = 0x7001

		// "." or .nomedia
		fun isHiddenDir(d: String): Boolean = d.split('/').any { it.startsWith(".") } ||
			Index.items.any { it.hidden && it.dir == d && !it.name.startsWith(".") }
	}

	private val ui = Handler(Looper.getMainLooper())
	private val cr get() = a.contentResolver
	private val sp = Prefs.sp(a)
	private var pending: (() -> Unit)? = null

	private fun toast(r: Int) = Toast.makeText(a, r, Toast.LENGTH_SHORT).show()

	fun onResult(req: Int, res: Int): Boolean {
		if (req != RC_WRITE) return false
		val p = pending
		pending = null
		if (res == Activity.RESULT_OK && p != null) {
			try { p() } catch (_: Exception) { toast(R.string.failed) }
		}
		return true
	}

	private fun scan(paths: List<String>) = MediaScannerConnection.scanFile(a, paths.toTypedArray(), null, null)

	private fun ask(sender: android.content.IntentSender) = a.startIntentSenderForResult(sender, RC_WRITE, null, 0, 0, 0)

	// delete //

	// Delete / trash
	fun delete(items: List<Item>, permanent: Boolean = false, done: () -> Unit) {
		val trash = sp.getBoolean(Prefs.TRASH, false) && !permanent
		val pins = sp.strSet(Prefs.PINS)
		if (pins.removeAll(items.map { it.path }.toSet())) sp.putSet(Prefs.PINS, pins)

		// hidden items go through SAF and cannot be trashed
		var failed = false
		for (m in items) {
			val doc = m.doc ?: continue
			try { if (!DocumentsContract.deleteDocument(cr, doc)) failed = true } catch (_: Exception) { failed = true }
		}
		if (items.any { it.doc != null }) App.dirty = true
		if (failed) toast(R.string.some_failed)
		val real = items.filter { it.id >= 0 }
		val finish = {
			App.dirty = true
			if (sp.getBoolean(Prefs.DELETE_EMPTY, false)) {
				for (d in items.map { it.dir }.distinct()) {
					val f = File(d)
					if (f.isDirectory && f.list()?.isEmpty() == true) f.delete()
				}
			}
			done()
		}
		if (real.isEmpty()) { finish(); return }
		when {
			Build.VERSION.SDK_INT >= 30 -> {
				val uris = real.map { it.uri!! }
				val pi = if (trash) MediaStore.createTrashRequest(cr, uris, true) else MediaStore.createDeleteRequest(cr, uris)
				pending = finish
				ask(pi.intentSender)
			}
			Build.VERSION.SDK_INT >= 29 -> del29(real, 0, finish)
			else -> {
				for (m in real) { File(m.path).delete(); try { cr.delete(m.uri!!, null, null) } catch (_: Exception) {} }
				scan(real.map { it.path })
				finish()
			}
		}
	}

	private fun del29(list: List<Item>, from: Int, finish: () -> Unit) {
		var i = from
		while (i < list.size) {
			try {
				cr.delete(list[i].uri!!, null, null)
				i++
			} catch (e: RecoverableSecurityException) {
				val next = i
				pending = { del29(list, next, finish) }
				ask(e.userAction.actionIntent.intentSender)
				return
			} catch (_: SecurityException) {
				i++
			}
		}
		finish()
	}

	// rename //

	fun rename(item: Item, newName: String, done: (Boolean) -> Unit) {
		val old = item.path
		val dstFile = File(item.dir, newName)
		if (dstFile.exists()) { done(false); return }
		fun fixPin() {
			val pins = sp.strSet(Prefs.PINS)
			if (pins.remove(old)) { pins.add(dstFile.path); sp.putSet(Prefs.PINS, pins) }
			App.dirty = true
		}
		val doc = item.doc
		if (doc != null) {
			try {
				item.doc = DocumentsContract.renameDocument(cr, doc, newName) ?: doc
				item.path = dstFile.path
				scan(listOf(old, dstFile.path))
				fixPin()
				done(true)
			} catch (_: Exception) { done(false) }
			return
		}
		if (item.id < 0 || Build.VERSION.SDK_INT < 29) {
			if (!File(old).renameTo(dstFile)) { done(false); return }
			item.path = dstFile.path
			if (item.id >= 0) {
				try {
					cr.update(item.uri!!, ContentValues().apply { put(MediaStore.MediaColumns.DATA, dstFile.path) }, null, null)
				} catch (_: Exception) { scan(listOf(old, dstFile.path)) }
			}
			fixPin()
			done(true)
			return
		}
		val uri = item.uri!!
		withWrite(listOf(uri)) {
			val cv = ContentValues().apply { put(MediaStore.MediaColumns.DISPLAY_NAME, newName) }
			cr.update(uri, cv, null, null)
			item.path = dstFile.path
			fixPin()
			done(true)
		}
	}

	private fun withWrite(uris: List<Uri>, action: () -> Unit) {
		try {
			action()
		} catch (e: SecurityException) {
			if (Build.VERSION.SDK_INT >= 30) {
				pending = action
				ask(MediaStore.createWriteRequest(cr, uris).intentSender)
			} else if (Build.VERSION.SDK_INT >= 29 && e is RecoverableSecurityException) {
				pending = action
				ask(e.userAction.actionIntent.intentSender)
			} else toast(R.string.failed)
		}
	}

	// copy / move

	fun transfer(items: List<Item>, dest: String, move: Boolean, done: () -> Unit) {
		val todo = items.filter { it.dir != dest }
		if (todo.isEmpty()) { done(); return }
		// within one volume MediaStore can really move the file: nothing is copied or deleted
		val target = volumePath(dest)
		if (move && Build.VERSION.SDK_INT >= 29 && target != null && !isHiddenDir(dest)) {
			val (direct, rest) = todo.partition { it.doc == null && it.id >= 0 && volumePath(it.dir)?.first == target.first }
			if (direct.isNotEmpty()) {
				moveInPlace(direct, dest, target.second) {
					if (rest.isEmpty()) done() else copyAll(rest, dest, true, done)
				}
				return
			}
		}
		copyAll(todo, dest, move, done)
	}

	private fun copyAll(todo: List<Item>, dest: String, move: Boolean, done: () -> Unit) {
		toast(R.string.working)
		Thread {
			val ok = ArrayList<Item>()
			for (m in todo) {
				try { if (copyOne(m, dest)) ok.add(m) } catch (_: Exception) { }
			}
			ui.post {
				App.dirty = true
				if (ok.size < todo.size) toast(R.string.some_failed)
				if (!move || ok.isEmpty()) { done(); return@post }
				val remove = { delete(ok, permanent = true, done = done) }
				// only MediaStore files bring up the system dialog
				if (Build.VERSION.SDK_INT >= 29 && ok.any { it.doc == null && it.id >= 0 }) announce(R.string.move_copied_allow, remove)
				else remove()
			}
		}.start()
	}

	private fun announce(msg: Int, then: () -> Unit) {
		Toast.makeText(a, msg, Toast.LENGTH_LONG).show()
		ui.postDelayed({ if (!a.isFinishing && !a.isDestroyed) then() }, 1200)
	}

	private fun volumePath(dir: String): Pair<String, String>? {
		val prim = Index.primary
		if (dir == prim || dir.startsWith("$prim/")) return Pair("external_primary", dir.removePrefix(prim).trim('/'))
		val p = dir.split('/')
		if (p.size < 4 || p[1] != "storage") return null
		return Pair(p[2].lowercase(), p.drop(3).joinToString("/"))
	}

	private fun moveOne(m: Item, dest: String, rel: String) {
		val name = unique(dest, m.name)
		val cv = ContentValues().apply {
			put(MediaStore.MediaColumns.RELATIVE_PATH, "$rel/")
			put(MediaStore.MediaColumns.DISPLAY_NAME, name)
		}
		check(cr.update(m.uri!!, cv, null, null) > 0)
		val pins = sp.strSet(Prefs.PINS)
		if (pins.remove(m.path)) { pins.add("$dest/$name"); sp.putSet(Prefs.PINS, pins) }
	}

	private fun moveInPlace(list: List<Item>, dest: String, rel: String, done: () -> Unit) {
		var failed = false
		val finish = {
			App.dirty = true
			if (failed) toast(R.string.some_failed)
			if (sp.getBoolean(Prefs.DELETE_EMPTY, false)) {
				for (d in list.map { it.dir }.distinct()) {
					val f = File(d)
					if (f.isDirectory && f.list()?.isEmpty() == true) f.delete()
				}
			}
			done()
		}
		var told = false
		fun step(from: Int) {
			for (i in from until list.size) {
				try {
					moveOne(list[i], dest, rel)
				} catch (e: Exception) {
					if (Build.VERSION.SDK_INT == 29 && e is RecoverableSecurityException) {
						val resume = {
							pending = { step(i) }
							ask(e.userAction.actionIntent.intentSender)
						}
						if (told) resume() else { told = true; announce(R.string.move_allow, resume) }
						return
					}
					failed = true
				}
			}
			finish()
		}
		if (Build.VERSION.SDK_INT >= 30) {
			announce(R.string.move_allow) {
				pending = { step(0) }
				ask(MediaStore.createWriteRequest(cr, list.map { it.uri!! }).intentSender)
			}
		} else step(0)
	}

	private fun unique(dir: String, name: String): String {
		if (!File(dir, name).exists()) return name
		val base = name.substringBeforeLast('.')
		val ext = name.substringAfterLast('.', "")
		for (n in 1..999) {
			val c = if (ext.isEmpty()) "$base ($n)" else "$base ($n).$ext"
			if (!File(dir, c).exists()) return c
		}
		return name
	}

	private fun copyOne(m: Item, dest: String): Boolean {
		val name = unique(dest, m.name.trimStart('.')) // a copy of a hidden file is a visible one
		if (isHiddenDir(dest)) return copyHidden(m, dest, name)
		if (Build.VERSION.SDK_INT < 29) {
			val dir = File(dest)
			dir.mkdirs()
			val f = File(dir, name)
			m.open(a).use { i -> f.outputStream().use { o -> i.copyTo(o) } }
			scan(listOf(f.path))
			return true
		}
		val prim = Index.primary
		val vol: String
		val rel: String
		if (dest == prim || dest.startsWith("$prim/")) {
			vol = MediaStore.VOLUME_EXTERNAL_PRIMARY
			rel = dest.removePrefix(prim).trim('/')
		} else {
			val p = dest.split('/')
			if (p.size < 4 || p[1] != "storage") return false
			vol = p[2].lowercase()
			rel = p.drop(3).joinToString("/")
		}
		val col = if (m.video) MediaStore.Video.Media.getContentUri(vol) else MediaStore.Images.Media.getContentUri(vol)
		val cv = ContentValues().apply {
			put(MediaStore.MediaColumns.DISPLAY_NAME, name)
			put(MediaStore.MediaColumns.MIME_TYPE, Mimes.of(name, m.video))
			put(MediaStore.MediaColumns.RELATIVE_PATH, rel)
			put(MediaStore.MediaColumns.IS_PENDING, 1)
		}
		val target = cr.insert(col, cv) ?: return false
		try {
			m.open(a).use { i -> cr.openOutputStream(target)!!.use { o -> i.copyTo(o) } }
			cr.update(target, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
			return true
		} catch (e: Exception) {
			cr.delete(target, null, null)
			throw e
		}
	}

	/// MediaStore cannot write into hidden folders
	private fun copyHidden(m: Item, dest: String, name: String): Boolean {
		val parent = Saf.docUri(a, dest) ?: return false
		val target = DocumentsContract.createDocument(cr, parent, Mimes.of(name, m.video), name) ?: return false
		try {
			m.open(a).use { i -> cr.openOutputStream(target)!!.use { o -> i.copyTo(o) } }
			return true
		} catch (e: Exception) {
			DocumentsContract.deleteDocument(cr, target)
			throw e
		}
	}
}
