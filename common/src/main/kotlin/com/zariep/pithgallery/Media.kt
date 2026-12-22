package com.zariep.pithgallery

import android.content.ContentResolver
import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import java.io.File
import java.io.FileInputStream
import java.io.InputStream

class Item(val id: Long, var path: String, val date: Long, val video: Boolean, var doc: Uri? = null, val hidden: Boolean = false) {
	val name: String get() = path.substringAfterLast('/')
	val dir: String get() = path.substringBeforeLast('/')
	val gif: Boolean get() = path.endsWith(".gif", true)
	val uri: Uri?
		get() = doc ?: if (id < 0) null else ContentUris.withAppendedId(
			if (video) MediaStore.Video.Media.EXTERNAL_CONTENT_URI else MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id)
	val mime: String get() = Mimes.of(path, video)

	fun open(c: Context): InputStream {
		val d = doc ?: return FileInputStream(path)
		return c.contentResolver.openInputStream(d)!!
	}

	fun size(c: Context): Long {
		val d = doc ?: return File(path).length()
		return try { c.contentResolver.openFileDescriptor(d, "r")?.use { it.statSize } ?: 0L } catch (_: Exception) { 0L }
	}
}


object Unlisted {
	fun covers(e: String, m: Item): Boolean =
		if (e.endsWith("/")) (m.dir + "/").startsWith(e) else m.path == e || m.dir == e

	fun has(set: Set<String>, m: Item): Boolean = set.isNotEmpty() && set.any { covers(it, m) }
}

object Mimes {
	fun of(path: String, video: Boolean): String {
		val ext = path.substringAfterLast('.', "").lowercase()
		return MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: if (video) "video/*" else "image/*"
	}
}

object Index {
	@Volatile var items: List<Item> = emptyList()
	val primary: String = Environment.getExternalStorageDirectory().path

	@Synchronized
	fun load(ctx: Context) {
		val cr = ctx.contentResolver
		val out = ArrayList<Item>()
		try {
			query(cr, MediaStore.Images.Media.EXTERNAL_CONTENT_URI, false, out)
			query(cr, MediaStore.Video.Media.EXTERNAL_CONTENT_URI, true, out)
		} catch (_: SecurityException) { /* no permission yet */ }

		// Hidden items are not in MediaStor (use SAF)
		val hidden = Saf.scan(ctx, out.mapTo(HashSet()) { it.path })
		if (hidden.isNotEmpty()) {
			val paths = hidden.mapTo(HashSet()) { it.path }
			out.removeAll { it.path in paths } // stale MediaStore rows
			out.addAll(hidden)
		}
		out.sortByDescending { it.date }
		items = out
	}

	fun ensure(ctx: Context) { if (items.isEmpty()) load(ctx) }

	private fun query(cr: ContentResolver, uri: Uri, video: Boolean, out: MutableList<Item>) {
		val proj = arrayOf("_id", "_data", "datetaken", "date_modified")
		cr.query(uri, proj, null, null, null)?.use { c ->
			while (c.moveToNext()) {	/** All folders that contain at least one item, sorted by name. */
				val p = c.getString(1) ?: continue
				var d = c.getLong(2)
				if (d <= 0) d = c.getLong(3) * 1000
				out.add(Item(c.getLong(0), p, d, video))
			}
		}
	}

	fun dirs(): List<String> = items.map { it.dir }.distinct().sortedBy { it.lowercase() }
}
